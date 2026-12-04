package app.dialerthemes.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.dialerthemes.R

object Fonts {
    val inter = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_extrabold, FontWeight.ExtraBold),
    )
    val doto = FontFamily(Font(R.font.doto_black, FontWeight.Black))
    val spaceMono = FontFamily(
        Font(R.font.space_mono_regular, FontWeight.Normal),
        Font(R.font.space_mono_bold, FontWeight.Bold),
    )
    val roboto = FontFamily(
        Font(R.font.roboto_light, FontWeight.Light),
        Font(R.font.roboto_regular, FontWeight.Normal),
        Font(R.font.roboto_bold, FontWeight.Bold),
    )
    val figtree = FontFamily(
        Font(R.font.figtree_regular, FontWeight.Normal),
        Font(R.font.figtree_semibold, FontWeight.SemiBold),
        Font(R.font.figtree_bold, FontWeight.Bold),
    )
    val manrope = FontFamily(
        Font(R.font.manrope_regular, FontWeight.Normal),
        Font(R.font.manrope_semibold, FontWeight.SemiBold),
        Font(R.font.manrope_extrabold, FontWeight.ExtraBold),
    )
    val archivoBlack = FontFamily(Font(R.font.archivo_black, FontWeight.Normal))
    val archivo = FontFamily(
        Font(R.font.archivo_bold, FontWeight.Bold),
        Font(R.font.archivo_extrabold, FontWeight.ExtraBold),
    )
    val dmSerif = FontFamily(Font(R.font.dm_serif_display, FontWeight.Normal))
    val dmSans = FontFamily(
        Font(R.font.dm_sans_regular, FontWeight.Normal),
        Font(R.font.dm_sans_bold, FontWeight.Bold),
    )
    val interTight = FontFamily(
        Font(R.font.inter_tight_light, FontWeight.Light),
        Font(R.font.inter_tight_medium, FontWeight.Medium),
        Font(R.font.inter_tight_semibold, FontWeight.SemiBold),
    )
    val jetbrains = FontFamily(
        Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
        Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
        Font(R.font.jetbrains_mono_extrabold, FontWeight.ExtraBold),
    )
    val zenMaru = FontFamily(
        Font(R.font.zen_maru_bold, FontWeight.Bold),
        Font(R.font.zen_maru_black, FontWeight.Black),
    )
    val vt323 = FontFamily(Font(R.font.vt323_regular, FontWeight.Normal))
    val fredoka = FontFamily(
        Font(R.font.fredoka_semibold, FontWeight.SemiBold),
        Font(R.font.fredoka_bold, FontWeight.Bold),
    )
}
