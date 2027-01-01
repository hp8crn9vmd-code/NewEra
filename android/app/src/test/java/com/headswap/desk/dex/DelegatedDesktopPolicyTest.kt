package com.headswap.desk.dex

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Modifier
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class DelegatedDesktopPolicyTest {
    private val app = "com.headswap.desk"

    @Test fun preservesShizukuConstructorAlongsideExplicitDelegatedFactory() {
        assertTrue(Modifier.isPublic(DexUserService::class.java.getConstructor(Context::class.java).modifiers))
        assertTrue(Modifier.isStatic(DexUserService::class.java.getMethod("forDelegated", Context::class.java).modifiers))
        assertTrue(Modifier.isPublic(DexUserService::class.java.getMethod("shutdownDelegated").modifiers))
        assertEquals(1, DexUserService::class.java.constructors.count { !it.isSynthetic })
    }

    @Test fun acceptsOnlyOwnOrdinaryUidIncludingSecondaryUser() {
        DelegatedDesktopPolicy.requireOwner(10432, 10432, 10432)
        DelegatedDesktopPolicy.requireOwner(1010432, 1010432, 1010432)
        for ((process, target, caller) in listOf(Triple(2000, 10432, 10432), Triple(10432, 10432, 2000),
            Triple(10432, 10432, 10433), Triple(10432, 1010432, 10432), Triple(2000, 2000, 2000), Triple(0, 0, 0))) {
            try { DelegatedDesktopPolicy.requireOwner(process, target, caller); fail("Accepted mismatched/privileged UID") }
            catch (_: SecurityException) { }
        }
    }

    @Test fun losingEitherCorePermissionStopsNewPrivilegedWork() {
        DelegatedDesktopPolicy.requirePermissions(true, true)
        for ((trusted, input) in listOf(false to false, true to false, false to true)) {
            try { DelegatedDesktopPolicy.requirePermissions(trusted, input); fail("Accepted incomplete delegation") }
            catch (_: SecurityException) { }
        }
    }

    @Test fun homeTargetsOnlyExplicitGenericDesktopOnPositiveDisplay() {
        assertEquals(DelegatedDesktopPolicy.Component(app, DesktopModePolicy.ANDROID_HOME_CLASS, true),
            DelegatedDesktopPolicy.desktopComponent(DesktopModePolicy.ANDROID_DESKTOP, 42, app))
        assertEquals(DelegatedDesktopPolicy.Component(DesktopModePolicy.DRIVEDECK_PACKAGE, DesktopModePolicy.DRIVEDECK_HOME_CLASS, false),
            DelegatedDesktopPolicy.desktopComponent(DesktopModePolicy.DRIVEDECK, 42, app))
        for (mode in listOf(-1, DesktopModePolicy.SAMSUNG_DEX, 3)) {
            try { DelegatedDesktopPolicy.desktopComponent(mode, 42, app); fail("Accepted unsupported mode") }
            catch (_: IllegalArgumentException) { }
        }
        for (id in listOf(-1, 0)) {
            try { DelegatedDesktopPolicy.desktopComponent(DesktopModePolicy.ANDROID_DESKTOP, id, app); fail("Accepted phone/invalid display") }
            catch (_: IllegalArgumentException) { }
        }
    }

    private fun task(display: Int, user: Int = 0, base: String? = "com.example.map", top: String? = base) =
        DelegatedDesktopPolicy.Task(display, user, base, top)

    @Test fun mapsPanePreservesAnOpenNavigatorWithoutCallingMapsForeground() {
        val maps = "ru.yandex.yandexmaps"
        val navigator = "ru.yandex.yandexnavi"
        fun state(tasks: List<DelegatedDesktopPolicy.Task>, selected: String = maps) =
            DelegatedDesktopPolicy.taskState(42, 0, selected, true, tasks)
        // Navigator may occupy Maps' task, or may start a new task on this pane.
        assertEquals(-1, state(listOf(task(42, base = maps, top = navigator))))
        assertEquals(-1, state(listOf(task(42, base = navigator), task(42, base = maps))))
        assertEquals(-1, state(listOf(task(42, base = navigator))))
        assertEquals(2, state(listOf(task(42, base = navigator)), navigator))
        assertEquals(2, state(listOf(task(42, base = maps), task(42, base = navigator))))
        // Neither an unrelated foreground app nor Navigator on the phone/another tile/user owns this handoff.
        assertEquals(1, state(listOf(task(42, base = maps, top = "another.app"))))
        assertEquals(0, state(listOf(task(0, base = navigator), task(43, base = navigator),
            task(42, user = 10, base = navigator))))
        assertEquals(0, state(listOf(task(42, base = navigator)), "another.app"))
    }

    @Test fun taskObserverNeverTurnsMissingPermissionOrFailedQueryIntoAbsent() {
        assertEquals(-1, DelegatedDesktopPolicy.taskState(42, 0, "com.example.map", false, emptyList()))
        assertEquals(-1, DelegatedDesktopPolicy.taskState(42, 0, "com.example.map", false, listOf(task(42))))
        assertEquals(-1, DelegatedDesktopPolicy.taskState(42, 0, "com.example.map", true, null))
        assertEquals(0, DelegatedDesktopPolicy.taskState(42, 0, "com.example.map", true, emptyList()))
    }

    @Test fun taskObserverFiltersPhoneSiblingAndOtherUserBeforeTopDecision() {
        val unrelated = listOf(task(0), task(43), task(42, user = 10))
        assertEquals(0, DelegatedDesktopPolicy.taskState(42, 0, "com.example.map", true, unrelated))
        assertEquals(2, DelegatedDesktopPolicy.taskState(42, 0, "com.example.map", true, unrelated + task(42)))
    }

    @Test fun taskObserverDistinguishesBackgroundActivityFromTop() {
        assertEquals(1, DelegatedDesktopPolicy.taskState(42, 0, "com.example.map", true,
            listOf(task(42, base = "com.example.music"), task(42))))
        assertEquals(1, DelegatedDesktopPolicy.taskState(42, 0, "com.example.map", true,
            listOf(task(42, top = "com.example.dialog"))))
    }

    @Test(expected = IllegalArgumentException::class)
    fun taskObserverRejectsPhoneEvenWhenQueryPermissionMissing() {
        DelegatedDesktopPolicy.taskState(0, 0, "com.example.map", false, null)
    }

    private fun open(display: Int, app: String?, id: Int, user: Int = 0, top: String? = app) =
        DelegatedDesktopPolicy.Task(display, user, app, top, id)

    @Test fun theFrontOfOneDisplayIsNeverTakenFromAnother() {
        fun front(vararg tasks: DelegatedDesktopPolicy.Task) = DelegatedDesktopPolicy.front(42, 0, true, tasks.toList())
        val phone = open(0, "com.example.map", 1)
        assertEquals(FrontTask.NOTHING, front())
        assertEquals(FrontTask.NOTHING, front(phone, open(43, "com.example.map", 2), open(42, "com.example.map", 3, user = 10)))
        assertEquals(5, front(phone, open(42, "com.example.music", 5), open(42, "com.example.map", 6))?.taskId)
        assertNull("Not allowed to look", DelegatedDesktopPolicy.front(42, 0, false, emptyList()))
        assertNull("The list was not read", DelegatedDesktopPolicy.front(42, 0, true, null))
        assertNull("A task without a number", front(open(42, "com.example.map", -1)))
        assertThrows(IllegalArgumentException::class.java) { DelegatedDesktopPolicy.front(0, 0, true, emptyList()) }
    }

    @Test fun theFrontTaskTellsWhoStartedItAfterItsFirstPageIsGone() {
        val web = DelegatedDesktopPolicy.Task(42, 0, "com.example.browser", "com.example.browser", 7,
            rootPackage = "com.example.webapp", page = "com.example.browser/.Web#1")
        assertEquals(FrontTask(7, "com.example.webapp", "com.example.browser", "com.example.browser/.Web#1"),
            DelegatedDesktopPolicy.front(42, 0, true, listOf(web)))
    }

    @Test fun theFrontTaskSurvivesTheWayBetweenTheProcesses() {
        for (task in listOf(FrontTask.NOTHING, FrontTask(7, "a.b", "c.d", "c.d/.Main#2"), FrontTask(0, null, null, null),
            FrontTask(7, "a.b", "a.b", "a.b/.Film#1", fullscreen = true), FrontTask(7, "a.b", "a.b", "a.b/.Film#1", fullscreen = false)))
            assertEquals(task, FrontTask.decode(task.encode()))
        assertNull(FrontTask.decode(null))
        for (bad in listOf(arrayOf("7"), arrayOf("7", "a.b", "a.b", ""), arrayOf("x", "a.b", "a.b", "", ""), arrayOf("-1", "a.b", "a.b", "", ""), arrayOf("7", "a", "b", "c", "d")))
            assertNull(FrontTask.decode(bad))
    }

    @Test fun aPageThatHidesTheBarsIsOnTheWholeScreen() {
        fun front(types: Int?) = DelegatedDesktopPolicy.front(42, 0, true, listOf(open(42, "com.example.film", 7).copy(visibleTypes = types)))?.fullscreen
        assertEquals("As Android 16 says it for a film", true, front(-528))
        assertEquals(false, front(-9))
        assertNull("Before Android 16 nobody tells", front(null))
    }

    @Test fun closingEndsOnlyTheAppInFrontOnThisOneDisplay() {
        fun closed(vararg tasks: DelegatedDesktopPolicy.Task) = AppClosePolicy.tasks(42, 0, app, tasks.toList()).map { it.taskId }
        val phone = open(0, "com.example.map", 1)
        val behind = open(42, "com.example.music", 2)
        val front = open(42, "com.example.map", 3)
        assertEquals(listOf(3), closed(phone, open(43, "com.example.map", 9), front, behind))
        assertEquals("A second window of the same app goes with it", listOf(3, 4),
            closed(front, behind, open(42, "com.example.map", 4), phone))
        assertEquals("Another user's app is never first", listOf(3), closed(open(42, "com.example.music", 5, user = 10), front))
        assertEquals("A page of another app inside the task belongs to it", listOf(6),
            closed(open(42, "com.example.map", 6, top = "com.example.dialog")))
    }

    @Test fun closingDoesNothingWhereItCannotBeSure() {
        assertTrue(AppClosePolicy.tasks(42, 0, app, null).isEmpty())
        assertTrue(AppClosePolicy.tasks(42, 0, app, emptyList()).isEmpty())
        assertTrue(AppClosePolicy.tasks(42, 0, app, listOf(open(0, "com.example.map", 1))).isEmpty())
        assertTrue("NewEra never closes itself", AppClosePolicy.tasks(42, 0, app, listOf(open(42, app, 1), open(42, "com.example.map", 2))).isEmpty())
        assertTrue(AppClosePolicy.tasks(42, 0, app, listOf(open(42, null, 1), open(42, "com.example.map", 2))).isEmpty())
        assertTrue("Without its number", AppClosePolicy.tasks(42, 0, app, listOf(task(42))).isEmpty())
        for (id in listOf(-1, 0)) {
            try { AppClosePolicy.tasks(id, 0, app, listOf(open(id, "com.example.map", 1))); fail("Accepted the phone's screen") }
            catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun concurrentShutdownCannotAcknowledgeBeforeFirstProducerRelease() {
        val gate = DelegatedShutdownGate()
        val releasing = CountDownLatch(1)
        val mayRelease = CountDownLatch(1)
        val repeated = CountDownLatch(1)
        val threads = Executors.newFixedThreadPool(2)
        try {
            val first = threads.submit { gate.close {
                releasing.countDown()
                check(mayRelease.await(3, TimeUnit.SECONDS))
            } }
            assertTrue(releasing.await(1, TimeUnit.SECONDS))
            assertTrue(gate.started)
            try { gate.requireOpen(); fail("Late start admitted during terminal shutdown") }
            catch (_: IllegalStateException) { }
            val second = threads.submit {
                repeated.countDown()
                gate.close { fail("Repeated shutdown must not run another release") }
            }
            assertTrue(repeated.await(1, TimeUnit.SECONDS))
            try { second.get(100, TimeUnit.MILLISECONDS); fail("ACK before producer release") }
            catch (_: TimeoutException) { }
            mayRelease.countDown()
            first.get(1, TimeUnit.SECONDS)
            second.get(1, TimeUnit.SECONDS)
        } finally { mayRelease.countDown(); threads.shutdownNow() }
    }

    @Test fun failedShutdownNeverBecomesSuccessAckOnRetry() {
        val gate = DelegatedShutdownGate()
        val releaseFailure = IllegalStateException("producer still owns Surface")
        repeat(2) {
            try { gate.close { throw releaseFailure }; fail("Failed release acknowledged") }
            catch (error: IllegalStateException) { assertSame(releaseFailure, error) }
        }
    }
}
