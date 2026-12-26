package app.chhuti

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
            ExportTrip.writePdf(file, "Kyoto · ১০০ টাকা · 駅\n".repeat(140))
            val data = file.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue(data.startsWith("%PDF"))
            assertTrue(Regex("/Type */Page\\b").findAll(data).count() >= 3)
        } finally { file.delete() }
    }
}
