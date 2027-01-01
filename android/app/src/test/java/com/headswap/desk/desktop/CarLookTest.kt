package com.headswap.desk.desktop

import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.core.Contrast
import com.newera.launcher.core.Palette
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLookTest {
    @Test fun wordsCanBeReadInBothThemes() {
        for (theme in Palette.ALL.map { it.forProjection() }) for (ground in theme.textSurfaces())
            for (ink in listOf(theme.text(), theme.textMuted(), theme.accent(), InterfaceDesign.DANGER))
                assertTrue("%08x on %08x".format(Locale.ROOT, ink, ground), Contrast.ratio(ink, ground) >= 4.5)
    }
}
