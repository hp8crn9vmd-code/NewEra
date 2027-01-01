package com.headswap.desk.phone

import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.core.Contrast
import com.newera.launcher.core.Palette
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLookTest {
    private fun readable(ink: Int, ground: Int) =
        assertTrue("%08x on %08x".format(Locale.ROOT, ink, ground), Contrast.ratio(ink, ground) >= 4.5)

    @Test fun wordsCanBeReadInBothThemes() {
        for (theme in Palette.ALL.map { it.forProjection() }) for (ground in theme.textSurfaces())
            for (ink in listOf(theme.text(), theme.textMuted(), theme.accent(), InterfaceDesign.DANGER)) readable(ink, ground)
    }

    @Test fun initialsCanBeReadOnEveryPortrait() { for (ground in Portrait.TINTS) readable(Palette.DARK.text(), ground) }

    @Test fun answerAndEndCanBeRead() { for (ground in listOf(PhoneLook.ANSWER, PhoneLook.END)) readable(InterfaceDesign.foreground(ground), ground) }
}
