package cz.natsu.accountant.ui

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode

/** Web má stejné ikony jako [IconCatalog]. Po změně katalogu soubor přegeneruj: WEB_ICONS=write ./gradlew :app:testDebugUnitTest --tests "*WebIconsTest" */
class WebIconsTest {
    private fun n(f: Float) = BigDecimal(f.toDouble()).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    private fun j(c: String, vararg f: Float) = c + f.joinToString(" ") { n(it) }
    private fun b(x: Boolean) = if (x) 1f else 0f
    private fun node(p: PathNode): String = when (p) {
        is PathNode.Close -> "z"
        is PathNode.MoveTo -> j("M", p.x, p.y)
        is PathNode.RelativeMoveTo -> j("m", p.dx, p.dy)
        is PathNode.LineTo -> j("L", p.x, p.y)
        is PathNode.RelativeLineTo -> j("l", p.dx, p.dy)
        is PathNode.HorizontalTo -> j("H", p.x)
        is PathNode.RelativeHorizontalTo -> j("h", p.dx)
        is PathNode.VerticalTo -> j("V", p.y)
        is PathNode.RelativeVerticalTo -> j("v", p.dy)
        is PathNode.CurveTo -> j("C", p.x1, p.y1, p.x2, p.y2, p.x3, p.y3)
        is PathNode.RelativeCurveTo -> j("c", p.dx1, p.dy1, p.dx2, p.dy2, p.dx3, p.dy3)
        is PathNode.ReflectiveCurveTo -> j("S", p.x1, p.y1, p.x2, p.y2)
        is PathNode.RelativeReflectiveCurveTo -> j("s", p.dx1, p.dy1, p.dx2, p.dy2)
        is PathNode.QuadTo -> j("Q", p.x1, p.y1, p.x2, p.y2)
        is PathNode.RelativeQuadTo -> j("q", p.dx1, p.dy1, p.dx2, p.dy2)
        is PathNode.ReflectiveQuadTo -> j("T", p.x, p.y)
        is PathNode.RelativeReflectiveQuadTo -> j("t", p.dx, p.dy)
        is PathNode.ArcTo -> j("A", p.horizontalEllipseRadius, p.verticalEllipseRadius, p.theta, b(p.isMoreThanHalf), b(p.isPositiveArc), p.arcStartX, p.arcStartY)
        is PathNode.RelativeArcTo -> j("a", p.horizontalEllipseRadius, p.verticalEllipseRadius, p.theta, b(p.isMoreThanHalf), b(p.isPositiveArc), p.arcStartDx, p.arcStartDy)
    }
    private fun paths(g: VectorGroup): String = g.joinToString("") { x ->
        when (x) { is VectorPath -> x.pathData.joinToString("") { node(it) }; is VectorGroup -> paths(x) }
    }
    private fun path(v: ImageVector) = paths(v.root)

    @Test fun `web má stejné ikony`() {
        val text = "// Vygenerováno z IconCatalog.kt testem WebIconsTest, neupravovat ručně. [klíč, slova pro hledání, cesta 24×24]\n" +
            "export const CATALOG: [string, string, string][] = [\n" +
            IconCatalog.all.joinToString("") { "  ['${it.key}', '${it.words}', '${path(it.vector)}'],\n" } + "]\n"
        val f = File("../webapp/src/lib/iconCatalog.ts")
        if (System.getenv("WEB_ICONS") == "write") f.writeText(text)
        assertEquals(text, f.readText().replace("\r\n", "\n"))
    }
}
