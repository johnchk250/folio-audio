package com.example

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.player.FolioMediaLibraryService
import com.example.player.MonoAndBoostAudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaServiceNotificationTest {

    @Test
    fun `FolioMediaLibraryService registers session on create with custom skip buttons`() {
        val controller = Robolectric.buildService(FolioMediaLibraryService::class.java).create()
        val service = controller.get()
        try {
            assertEquals("Session must be registered immediately so Media3 posts notifications", 1, service.sessions.size)
            val session = service.sessions.first()
            assertNotNull(session)
            assertEquals(2, session.mediaButtonPreferences.size)
            assertEquals(FolioMediaLibraryService.ACTION_SKIP_BACK, session.mediaButtonPreferences[0].sessionCommand?.customAction)
            assertEquals(FolioMediaLibraryService.ACTION_SKIP_FORWARD, session.mediaButtonPreferences[1].sessionCommand?.customAction)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun `MonoAndBoostAudioProcessor consumes full input buffer including odd channel counts`() {
        val processor = MonoAndBoostAudioProcessor().apply {
            noiseReduction = true
            preAmpBoostDb = 6f
        }
        val format = AudioProcessor.AudioFormat(44100, 3, C.ENCODING_PCM_16BIT)
        val outFormat = processor.configure(format)
        assertEquals(format, outFormat)
        processor.flush()

        val input = ByteBuffer.allocateDirect(6 * 4 + 2).order(ByteOrder.nativeOrder())
        repeat(13) { input.putShort((it * 1000).toShort()) }
        input.flip()

        processor.queueInput(input)
        assertFalse("Input buffer must be completely consumed", input.hasRemaining())
        val output = processor.output
        assertTrue("Output buffer should contain processed samples", output.remaining() == 26)
    }
}
