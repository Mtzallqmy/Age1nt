package dev.maagent.capture

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

class FramePolicyTest {
    @Test fun previewSizeIsSmallAndCannotOverflow() {
        assertEquals(320 to 640, FramePolicy.size(1440, 2880))
        assertEquals(1 to 640, FramePolicy.size(1, 32768))
        assertEquals(1 to 1, FramePolicy.size(1, 1))
        assertNull(FramePolicy.size(Int.MAX_VALUE, 100))
        assertNull(FramePolicy.size(0, 100))
    }
    @Test fun rowPaddingAndStartingOffsetNeverEnterFrame() {
        val source = ByteBuffer.wrap(byteArrayOf(42, 1,2,3,4, 99,99, 5,6,7,8)).apply { position(1) }
        val packed = checkNotNull(FramePolicy.pack(source,1,2,4,6))
        assertArrayEquals(byteArrayOf(1,2,3,4,5,6,7,8),packed.array())
        assertEquals(1,source.position())
        assertNull(FramePolicy.pack(source,1,2,4,7))
        assertNull(FramePolicy.pack(source,1,2,3,6))
        assertNull(FramePolicy.pack(source,640,640,4,Int.MAX_VALUE))
    }
    @Test fun protectedOrTransparentFramesAreIndeterminate() {
        assertFalse(FramePolicy.hasVisibleContent(ByteBuffer.wrap(byteArrayOf(0,0,0,-1))))
        assertFalse(FramePolicy.hasVisibleContent(ByteBuffer.wrap(byteArrayOf(-1,-1,-1,0))))
        val valid = ByteBuffer.wrap(byteArrayOf(0,0,0,-1,0,100,0,-1))
        assertTrue(FramePolicy.hasVisibleContent(valid))
        assertEquals(0,valid.position())
    }
    @Test fun everyFrameNeedsASeparateGrantAndOneCapture() {
        var clock = 10L
        var seq = 0
        val gate = FrameGate({clock}) { (++seq).toString() }
        val lost = gate.begin()
        val current = gate.begin()
        assertFalse(gate.approve(lost))
        assertFalse(gate.claim(current))
        assertTrue(gate.approve(current))
        assertFalse(gate.approve(current))
        assertTrue(gate.claim(current))
        assertFalse(gate.claim(current))
        assertTrue(gate.finish(current))
        assertFalse(gate.finish(current))
        gate.reset()
        assertFalse(gate.matches(current,FrameGate.Stage.PREVIEW))
        val late = gate.begin()
        clock += FramePolicy.PICKER_TTL
        assertFalse(gate.approve(late))
    }
    @Test fun sessionIncludesDispatchTimeAndCannotResumeAfterRevocation() {
        var clock = 0L
        val gate = FrameGate({clock})
        val current = gate.begin()
        assertTrue(gate.approve(current))
        clock += FramePolicy.FRAME_TTL - 1
        assertTrue(gate.claim(current))
        clock++
        assertFalse(gate.finish(current))
        gate.reset()
        assertFalse(gate.claim(current))
    }
}
