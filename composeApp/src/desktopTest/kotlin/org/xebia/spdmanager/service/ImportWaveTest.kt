package org.xebia.spdmanager.service

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.xebia.spdmanager.audio.DecodedAudio
import org.xebia.spdmanager.audio.DeviceAudioWriter
import org.xebia.spdmanager.model.Device
import org.xebia.spdmanager.model.Wave
import org.xebia.spdmanager.model.list.Category
import org.xebia.spdmanager.model.list.ListedWave
import org.xebia.spdmanager.model.list.WaveListsHolder
import org.xebia.spdmanager.model.setup.SetupConfig
import org.xebia.spdmanager.model.system.SystemConfig
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ImportWaveTest {
    private val dir: File = Files.createTempDirectory("spd-import").toFile()
    private val root = File(dir, "device").apply { File(this, "SYSTEM").mkdirs() }
    private val existing = Wave(1, "Kick", "00/Kick.wav", 0, 1200, 4, 1, 0, 0)

    /** Import never reads the setup/system settings, so blank instances are enough. */
    private inline fun <reified T> blank(): T {
        val unsafe = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        return (unsafe.get(null) as sun.misc.Unsafe).allocateInstance(T::class.java) as T
    }

    private val manager = DeviceManager().apply {
        val lists = mapOf(Category("Default", 0) to listOf(ListedWave(1, "Kick")))
        device = Device(
            blank<SetupConfig>(), blank<SystemConfig>(), emptyList(), listOf(existing),
            WaveListsHolder(listOf(ListedWave(1, "Kick")), lists, lists), root.path
        )
    }

    private fun source(name: String) = File(dir, name).also {
        DeviceAudioWriter.write(DecodedAudio(listOf(FloatArray(44100) { 0.1f }), 44100), it)
    }

    private fun importedFiles() = File(root, "WAVE").walkTopDown().toList().filter { it.exists() && it.name != "WAVE" }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `edits made during the conversion are kept and a second import is refused`() = runBlocking {
        val first = async { manager.importWave(source("Snare.wav"), "Default") }
        while (!manager.isImporting.value) yield()
        val second = manager.importWave(source("Hat.wav"), "Default")
        manager.updateWave(1) { it.copy(start = 123) }

        assertIs<DeviceManager.ImportResult.Error>(second)
        assertTrue("still running" in second.message)
        assertIs<DeviceManager.ImportResult.Success>(first.await())
        assertEquals(listOf(123, 0), manager.device!!.waves.map { it.start })
        assertTrue(File(root, "WAVE/DATA/00/Snare.wav").exists())
        assertTrue(File(root, "WAVE/PRM/00/01.spd").exists())
        assertFalse(manager.isImporting.value)
    }

    @Test
    fun `switching device during the conversion cancels the import and leaves nothing`() = runBlocking {
        val import = async { manager.importWave(source("Snare.wav"), "Default") }
        while (!manager.isImporting.value) yield()
        manager.device = manager.device!!.copy(rootPath = File(dir, "other").path)

        assertIs<DeviceManager.ImportResult.Error>(import.await())
        assertEquals(1, manager.device!!.waves.size)
        assertTrue(importedFiles().none { it.isFile }, "${importedFiles()}")
    }

    @Test
    fun `an unreadable file leaves nothing and allows the next import`() = runBlocking {
        val junk = File(dir, "Junk.mp3").apply { writeBytes(ByteArray(5000) { it.toByte() }) }
        assertIs<DeviceManager.ImportResult.Error>(manager.importWave(junk, "Default"))
        assertTrue(importedFiles().none { it.isFile }, "${importedFiles()}")
        assertIs<DeviceManager.ImportResult.Success>(manager.importWave(source("Snare.wav"), "Default"))
        Unit
    }
}
