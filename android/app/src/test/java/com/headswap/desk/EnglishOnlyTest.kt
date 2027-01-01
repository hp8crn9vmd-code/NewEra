package com.headswap.desk

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The repository is in English only. Text in another script is allowed only where it is data the app has to recognise:
 * directions and street names as Russian navigators write them, labels inside the DriveDeck APK, and for the voice
 * search the names of search bars and message boxes and what a driver says to open an app or to call somebody. The phone
 * finds Arabic names, also by the letters on the keys. The rows of Android's settings that lead to the pairing code are
 * recognised by their names on an Arabic phone too.
 */
class EnglishOnlyTest {
    private val root: File = generateSequence(File(System.getProperty("user.dir")!!).absoluteFile) { it.parentFile }
        .first { File(it, "tools/logdiag_cases/cases.json").isFile }

    private val allowed = setOf(
        "android/app/src/main/java/com/headswap/desk/NavigationStreetNames.kt",
        "android/app/src/main/java/com/headswap/desk/cluster/NavigationHint.kt",
        "android/app/src/main/java/com/headswap/desk/dex/PairingPage.kt",
        "android/app/src/main/java/com/headswap/desk/phone/PhoneBook.kt",
        "android/app/src/main/java/com/headswap/desk/phone/PhoneText.kt",
        "android/app/src/main/java/com/headswap/desk/phone/SpokenCall.kt",
        "android/app/src/main/java/com/headswap/desk/voice/FieldWords.kt",
        "android/app/src/main/java/com/headswap/desk/voice/SpokenApp.kt",
        "android/app/src/test/java/com/headswap/desk/HondaClusterRoadTest.kt",
        "android/app/src/test/java/com/headswap/desk/NavigationHintsSessionTest.kt",
        "android/app/src/test/java/com/headswap/desk/NavigationStreetNamesTest.kt",
        "android/app/src/test/java/com/headswap/desk/ProtocolLogPolicyTest.kt",
        "android/app/src/test/java/com/headswap/desk/aa/AaMetaTest.kt",
        "android/app/src/test/java/com/headswap/desk/cluster/ForegroundYandexManeuverTest.kt",
        "android/app/src/test/java/com/headswap/desk/cluster/NavigationAdapterPolicyTest.kt",
        "android/app/src/test/java/com/headswap/desk/cluster/NavigationHintTest.kt",
        "android/app/src/test/java/com/headswap/desk/cluster/ShellManeuverSampleTest.kt",
        "android/app/src/test/java/com/headswap/desk/cluster/YandexNextRoadTest.kt",
        "android/app/src/test/java/com/headswap/desk/dex/PairingPageTest.kt",
        "android/app/src/test/java/com/headswap/desk/dex/ShellGuidanceWireTest.kt",
        "android/app/src/test/java/com/headswap/desk/phone/PhoneBookTest.kt",
        "android/app/src/test/java/com/headswap/desk/phone/PhoneTextTest.kt",
        "android/app/src/test/java/com/headswap/desk/phone/SpokenCallTest.kt",
        "android/app/src/test/java/com/headswap/desk/voice/FieldFinderTest.kt",
        "android/app/src/test/java/com/headswap/desk/voice/SpokenAppTest.kt",
        "android/app/src/test/java/com/headswap/desk/voice/VoiceDeliveryTest.kt",
        "tools/drivedeck-companion/patch.py",
        "tools/drivedeck-companion/patch_069.py",
    )

    private val textFiles = setOf("kt", "java", "aidl", "kts", "xml", "md", "json", "py", "in", "log", "yml", "yaml",
        "toml", "properties", "txt", "js", "mjs", "ts", "sql", "sh", "html", "gitignore", "csv")

    private fun foreign(c: Char): Boolean = c.isLetter() && Character.UnicodeScript.of(c.code) !in
        setOf(Character.UnicodeScript.LATIN, Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED,
            Character.UnicodeScript.GREEK)

    @Test
    fun onlyRecognitionDataIsNotEnglish() {
        val skip = setOf(".git", ".gradle", ".kotlin", ".idea", "build", "node_modules", "__pycache__", ".wrangler")
        val found = root.walk().onEnter { it.name !in skip }
            .filter { it.isFile && it.extension in textFiles && it.name != "local.properties" }
            .filter { f -> f.readText(Charsets.UTF_8).any(::foreign) }
            .map { it.relativeTo(root).invariantSeparatorsPath }.toSet()
        assertEquals("files with text that is not English", emptySet<String>(), found - allowed)
        assertEquals("exceptions that are no longer needed", emptySet<String>(), allowed - found)
    }

    /** Without a locale an Arabic phone writes these numbers in Arabic digits, also in the logs. */
    @Test
    fun numbersAreWrittenTheSameOnEveryPhone() {
        val number = Regex("""%(\d+\$)?[-+0, ]*\d*(\.\d+)?[df][^\n]*"\)*\s*\.format\((?!\s*Locale\.)""")
        val found = File(root, "android/app/src/main/java").walk().filter { it.extension == "kt" }
            .flatMap { f -> number.findAll(f.readText()).map { "${f.name}: ${it.value.take(80)}" } }.toList()
        assertEquals("numbers formatted in the language of the phone", emptyList<String>(), found)
    }
}
