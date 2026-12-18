package newera.desk.input

import carlife.phone.protocol.HardKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeysTest {
    @Test fun homeShowsTheDesktop() {
        assertEquals(KeyAction.ShowDesktop, Keys.map(HardKey.HOME))
        assertEquals(KeyAction.ShowDesktop, Keys.map(HardKey.MAIN))
    }

    @Test fun backAndKnob() {
        assertEquals(KeyAction.Inject(4), Keys.map(HardKey.BACK))
        assertEquals(KeyAction.Inject(20), Keys.map(HardKey.SELECTOR_NEXT))
        assertEquals(KeyAction.Inject(19), Keys.map(HardKey.SELECTOR_PREVIOUS))
        assertEquals(KeyAction.Inject(87), Keys.map(HardKey.SEEK_ADD))
    }

    @Test fun volumeStaysWithTheHeadUnit() {
        assertNull(Keys.map(HardKey.VOLUME_ADD))
    }
}
