package app.chhuti

import app.chhuti.ui.ExportTrip
import app.chhuti.ui.Piece
import app.chhuti.ui.Words
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PdfTest {
    @Test fun longItineraryProducesMultiplePages() {
        val file = File.createTempFile("export", ".pdf")
        try {
            ExportTrip.writePdf(file, List(140) { Piece(Piece.Kind.TEXT, "Kyoto · ১০০ টাকা · 駅") }, Words(androidx.test.core.app.ApplicationProvider.getApplicationContext()), "Trip")
            val data = file.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue(data.startsWith("%PDF"))
            assertTrue(Regex("/Type */Page\\b").findAll(data).count() >= 3)
        } finally { file.delete() }
    }
}
