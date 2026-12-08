package dev.maagent.observation

import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class OreoPngTest {
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNgYGAAAAAEAAH2FzhVAAAAAElFTkSuQmCC")

    @Test fun rejectsTruncationTrailingBytesAndInvalidCrc() {
        assertEquals(1 to 1, OreoPng.dimensions(png))
        assertNull(OreoPng.dimensions(png.copyOf(png.size - 1)))
        assertNull(OreoPng.dimensions(png + 0.toByte()))
        png[20] = 5
        assertNull(OreoPng.dimensions(png))
    }
}
