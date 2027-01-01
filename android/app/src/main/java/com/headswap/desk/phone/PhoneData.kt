package com.headswap.desk.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CallLog
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.util.LruCache
import com.headswap.desk.AppLog
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Contacts and recent calls for the car screen. They are read from Android's own lists, stay in the memory of the phone
 * while the car shows them, and are forgotten afterwards. Nothing of them is stored, sent or written to the log.
 */
internal class PhoneData(context: Context, private val changed: () -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    /** A row that is still drawn while the car page ends may ask for its picture. Nobody answers then, and nothing breaks. */
    private val worker = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, LinkedBlockingQueue(), { Thread(it, "newera-phone").apply { isDaemon = true } }, ThreadPoolExecutor.DiscardPolicy())
    private val photos = LruCache<String, Bitmap>(60)
    private val asked = HashSet<String>()
    private val written = HashMap<String, String>()
    private val country by lazy { country() }
    private var run = 0
    private var watchesPeople = false
    private var watchesCalls = false
    private var loading = false
    /** Readings without an answer, one after the other. */
    private var failed = 0

    var book = PhoneBook.EMPTY
        private set
    var calls: List<PastCall> = emptyList()
        private set
    /** False until the lists were read once. */
    var loaded = false
        private set
    val mayReadPeople get() = has(Manifest.permission.READ_CONTACTS)
    val mayReadCalls get() = has(Manifest.permission.READ_CALL_LOG)
    val mayDeleteCalls get() = has(Manifest.permission.WRITE_CALL_LOG)

    private val peopleObserver = observer { read(people = true, calls = false) }
    private val callsObserver = observer { read(people = false, calls = true) }

    /** Contacts that are being synchronised report hundreds of changes. One reading after the last of them is enough. */
    private fun observer(read: () -> Unit) = object : ContentObserver(main) {
        private val later = Runnable(read)
        override fun onChange(selfChange: Boolean) {
            main.removeCallbacks(later)
            main.postDelayed(later, 700)
        }
    }

    /** Also when Android has just been told to allow more. */
    fun start() {
        val people = mayReadPeople && !watchesPeople
        val log = mayReadCalls && !watchesCalls
        if (people) watchesPeople = watch(Phone.CONTENT_URI, peopleObserver)
        if (log) watchesCalls = watch(CallLog.Calls.CONTENT_URI, callsObserver)
        if (people || log) read(people, log)
        else if (!loaded && !loading) { loaded = true; changed() }
    }

    fun stop() {
        run++
        loading = false
        failed = 0
        main.removeCallbacksAndMessages(null)
        if (watchesPeople) app.contentResolver.unregisterContentObserver(peopleObserver)
        if (watchesCalls) app.contentResolver.unregisterContentObserver(callsObserver)
        watchesPeople = false
        watchesCalls = false
        book = PhoneBook.EMPTY
        calls = emptyList()
        loaded = false
        photos.evictAll()
        asked.clear()
        written.clear()
    }

    fun close() { stop(); worker.shutdownNow() }

    private fun has(permission: String) = app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun watch(uri: Uri, observer: ContentObserver) = runCatching { app.contentResolver.registerContentObserver(uri, true, observer) }.isSuccess

    private fun read(people: Boolean, calls: Boolean) {
        val mine = run
        loading = true
        worker.execute {
            val started = SystemClock.elapsedRealtime()
            val log = if (calls) attempt("call log", ::readCalls) else null
            val book = if (people) attempt("contacts", ::readPeople)?.let(::PhoneBook) else null
            val took = SystemClock.elapsedRealtime() - started
            main.post {
                if (mine != run) return@post
                loading = false
                loaded = true
                log?.let { this.calls = it }
                book?.let { this.book = it }
                // Right after the phone has started, its own lists may not answer yet.
                val again = (calls && log == null && mayReadCalls) to (people && book == null && mayReadPeople)
                if ((again.first || again.second) && failed++ < TRIES) main.postDelayed({ if (mine == run) read(again.second, again.first) }, 2_000L * failed)
                else if (!again.first && !again.second) failed = 0
                if (took > 1_500) AppLog.i("PHONE lists were read in $took ms", false)
                changed()
            }
        }
    }

    /** What failed is said without its text: the text of a provider can hold a name or a number. */
    private fun <T> attempt(what: String, read: () -> T): T? = runCatching(read)
        .onFailure { AppLog.i("PHONE $what could not be read: ${it.javaClass.simpleName}", false) }.getOrNull()

    private fun readPeople(): List<Person> {
        class Building(val id: Long, val name: String, val photo: String?, val favorite: Boolean) { val numbers = ArrayList<PersonNumber>() }
        val people = LinkedHashMap<Long, Building>()
        app.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.TYPE, Phone.LABEL,
            Phone.IS_SUPER_PRIMARY, Phone.PHOTO_URI, Phone.STARRED), null, null, null)?.use { row ->
            while (row.moveToNext()) {
                val number = row.getString(2)?.trim().orEmpty()
                if (number.none(Char::isDigit)) continue
                val name = row.getString(1)?.trim().orEmpty().ifEmpty { number }
                val person = people.getOrPut(row.getLong(0)) { Building(row.getLong(0), name, row.getString(6), row.getInt(7) != 0) }
                // The same number often comes from two accounts.
                if (person.numbers.any { PhoneText.same(it.number, number) }) continue
                person.numbers += PersonNumber(number, kind(row.getInt(3), row.getString(4)), row.getInt(5) != 0)
            }
        }
        val order = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.SECONDARY }
        return people.values.map { Person(it.id, it.name, it.numbers, it.photo, it.favorite) }
            .map { it to order.getCollationKey(it.name) }
            .sortedWith(compareBy<Pair<Person, java.text.CollationKey>> { PhoneText.letter(it.first.name) == "#" }.thenBy { it.second }).map { it.first }
    }

    /** In English like every page of NewEra. Android would answer in the language of the phone. */
    private fun kind(type: Int, label: String?) = when (type) {
        Phone.TYPE_MOBILE, Phone.TYPE_WORK_MOBILE -> "Mobile"
        Phone.TYPE_HOME -> "Home"
        Phone.TYPE_WORK, Phone.TYPE_COMPANY_MAIN -> "Work"
        Phone.TYPE_MAIN -> "Main"
        Phone.TYPE_CAR -> "Car"
        Phone.TYPE_CUSTOM -> label?.trim().orEmpty().ifEmpty { "Phone" }
        else -> "Phone"
    }

    private fun readCalls(): List<PastCall> {
        val found = ArrayList<PastCall>()
        val limited = CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, MOST_CALLS.toString()).build()
        app.contentResolver.query(limited, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION,
            CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER_PRESENTATION, CallLog.Calls._ID), null, null, CallLog.Calls.DEFAULT_SORT_ORDER)?.use { row ->
            while (row.moveToNext() && found.size < MOST_CALLS) {
                val kind = when (row.getInt(1)) {
                    CallLog.Calls.INCOMING_TYPE, CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> PastCall.Kind.INCOMING
                    CallLog.Calls.OUTGOING_TYPE -> PastCall.Kind.OUTGOING
                    CallLog.Calls.MISSED_TYPE -> PastCall.Kind.MISSED
                    CallLog.Calls.REJECTED_TYPE -> PastCall.Kind.DECLINED
                    CallLog.Calls.VOICEMAIL_TYPE -> PastCall.Kind.VOICEMAIL
                    else -> continue // A blocked caller is nobody to show.
                }
                val number = row.getString(0).orEmpty()
                found += PastCall(number, kind, row.getLong(2), row.getLong(3), row.getString(4)?.trim().orEmpty(),
                    hidden = row.getInt(5) != CallLog.Calls.PRESENTATION_ALLOWED || number.startsWith("-"), id = row.getLong(6))
            }
        }
        return found
    }

    /** Takes calls out of Android's own list, so they are gone on the phone too. [which] null: all of them. */
    fun delete(which: List<PastCall>?, done: (Boolean) -> Unit) {
        worker.execute {
            val gone = attempt("call log (to delete)") {
                if (which == null) app.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null)
                else which.map { it.id }.chunked(200).sumOf { ids -> app.contentResolver.delete(CallLog.Calls.CONTENT_URI, "${CallLog.Calls._ID} IN (${ids.joinToString(",")})", null) }
            } ?: 0
            main.post { if (gone > 0 && watchesCalls) read(people = false, calls = true); done(gone > 0) }
        }
    }

    /** The mailbox of the SIM card. Empty if it has none. */
    @android.annotation.SuppressLint("MissingPermission")
    fun mailbox(): String = runCatching { app.getSystemService(TelephonyManager::class.java)?.voiceMailNumber }.getOrNull().orEmpty()

    // ---------------------------------------------------------------- how numbers and times are written

    private fun country(): String = app.getSystemService(TelephonyManager::class.java)?.let { phone ->
        runCatching { phone.simCountryIso.orEmpty().ifEmpty { phone.networkCountryIso.orEmpty() } }.getOrDefault("")
    }.orEmpty().ifEmpty { Locale.getDefault().country }.uppercase(Locale.ROOT)

    fun readable(number: String): String = written.getOrPut(number) {
        PhoneText.readable(number, runCatching { PhoneNumberUtils.formatNumber(number, country) }.getOrNull())
    }

    private val hours24 get() = DateFormat.is24HourFormat(app)
    private fun format(pattern: String, at: Long) = SimpleDateFormat(pattern, Locale.ENGLISH).format(Date(at))

    fun clock(at: Long): String = format(if (hours24) "HH:mm" else "h:mm a", at)

    fun ago(at: Long, now: Long = System.currentTimeMillis()): String = PhoneText.ago(at, now, ::day, ::clock, { format("EEE", it) },
        { format(if (sameYear(it, now)) "d MMM" else "d MMM yyyy", it) })

    /** The same for a list: the day alone is enough once it is not today. */
    fun lately(at: Long, now: Long = System.currentTimeMillis()): String = PhoneText.ago(at, now, ::day, { if (day(it) == day(now)) clock(it) else "" },
        { format("EEEE", it) }, { format(if (sameYear(it, now)) "d MMM" else "d MMM yyyy", it) })

    fun day(at: Long): Long = Math.floorDiv(at + TimeZone.getDefault().getOffset(at), 86_400_000L)

    private fun sameYear(one: Long, other: Long) = Calendar.getInstance().let { calendar ->
        calendar.timeInMillis = one
        val year = calendar.get(Calendar.YEAR)
        calendar.timeInMillis = other
        year == calendar.get(Calendar.YEAR)
    }

    // ---------------------------------------------------------------- pictures

    /** The picture if it is there already. Otherwise it is read, and [changed] says that it has come. */
    fun photo(uri: String?, ready: () -> Unit): Bitmap? {
        if (uri == null) return null
        photos.get(uri)?.let { return it }
        if (!asked.add(uri)) return null
        val mine = run
        worker.execute {
            val picture = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, Uri.parse(uri))) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val shorter = minOf(info.size.width, info.size.height)
                    if (shorter > PHOTO_PX) decoder.setTargetSampleSize((shorter / PHOTO_PX).coerceAtLeast(1))
                }
            }.getOrNull() ?: return@execute
            main.post { if (mine == run) { photos.put(uri, picture); asked.remove(uri); ready() } }
        }
        return null
    }

    private companion object {
        const val MOST_CALLS = 300
        const val PHOTO_PX = 288
        const val TRIES = 4
    }
}
