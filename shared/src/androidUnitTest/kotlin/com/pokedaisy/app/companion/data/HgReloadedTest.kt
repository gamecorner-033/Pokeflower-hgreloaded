package com.pokedaisy.app.companion.data

import com.pokedaisy.app.companion.data.save.Gen4Layout
import com.pokedaisy.app.companion.data.save.SaveEditorHacks
import java.io.File
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pokémon HeartGold Reloaded ([HgReloaded]): rebuild-proof `"HGRL"` detection, dynamic overlay/table decoding,
 * and Save Editor / DEX extraction (full ROM assertions run when `-DhgReloadedRom=` or local `test.nds` exists).
 */
class HgReloadedTest {
    private val rom: File? = System.getProperty("hgReloadedRom")
        ?.takeIf { it.isNotBlank() }
        ?.let(::File)
        ?.takeIf { it.isFile }
        ?: File("H:/hgreloaded backup/hg-engine/hg-engine/test.nds").takeIf { it.isFile }

    @After
    fun reset() {
        hgReloaded = false
        heartfeltGold = false
        HgReloaded.data = null
        HeartfeltGold.data = null
        NdsArt.names = null
        SaveEditorHacks.enabled = false
        romGameCode = ""
    }

    @Test
    fun `species mapping and synthetic HGRL signature detection`() {
        assertEquals(1, HgReloaded.speciesOf(1))
        assertEquals(493, HgReloaded.speciesOf(493))
        assertEquals(544, HgReloaded.speciesOf(494))
        assertEquals(1075, HgReloaded.speciesOf(1025))
        assertEquals(0, HgReloaded.speciesOf(1026))
        assertEquals(494, HgReloaded.nationalOf(544))
        assertEquals(1025, HgReloaded.nationalOf(1075))
        assertEquals(0, HgReloaded.nationalOf(494))
        assertEquals(0, HgReloaded.nationalOf(505))

        val header = ByteArray(0x60).apply {
            "IPKE".encodeToByteArray().copyInto(this, 0x0C)
            this[0x1E] = 0
            // arm9 offset = 0x4000
            this[0x20] = 0x00; this[0x21] = 0x40; this[0x22] = 0x00; this[0x23] = 0x00
            // Also give HeartfeltGold's SIG + overlay count to verify HeartfeltGold yields to HGRL.
            this[0x2C] = 0xF8.toByte(); this[0x2D] = 0x1E; this[0x2E] = 0x11
            val y9 = HeartfeltGold.OVERLAY_TABLE_SIZE
            this[0x54] = (y9 and 0xFF).toByte(); this[0x55] = ((y9 shr 8) and 0xFF).toByte()
        }
        val sig = "HGRL\u0001\u0000\u0000\u0000".encodeToByteArray()
        val reader: (Long, Int) -> ByteArray? = { off, len ->
            when (off) {
                0L -> header.copyOfRange(0, minOf(len, header.size))
                0x4000L + HgReloaded.MAGIC_ARM9_OFFSET -> sig.copyOfRange(0, minOf(len, sig.size))
                else -> null
            }
        }
        assertTrue(HgReloaded.matches(reader))
        assertFalse(HeartfeltGold.matches(reader))
    }

    @Test
    fun `built test rom - dynamic tables, OV130 Fairy chart, OV129 icons and save data`() {
        val file = rom ?: return
        val path = file.toOkioPath()
        assertTrue(HgReloaded.matches(path))
        assertFalse(HeartfeltGold.matches(path))

        val names = NdsArt.readNames(path)!!
        assertTrue(names.species.size > 1075)
        assertTrue(names.species[1].isNotBlank())
        assertTrue(names.species[544].isNotBlank())
        assertTrue(names.species[1075].isNotBlank())

        val data = NdsArt.readHgReloaded(path)!!
        assertEquals(SpeciesTypes(12, 3), data.speciesTypes[1])
        assertEquals(SpeciesTypes(14, 10), data.speciesTypes[544])
        assertEquals(SpeciesTypes(3, 7), data.speciesTypes[1075])
        assertEquals(50, data.typeChart[1 * 100 + 9])   // Fighting -> Fairy 0.5x
        assertEquals(200, data.typeChart[3 * 100 + 9])  // Poison -> Fairy 2.0x
        assertEquals(200, data.typeChart[9 * 100 + 1])  // Fairy -> Fighting 2.0x
        assertEquals(50, data.typeChart[9 * 100 + 10])  // Fairy -> Fire 0.5x
        assertTrue(data.wildRates.isNotEmpty())

        val icons = NdsArt.monIcons(path)!!
        assertNotNull(icons.get(1))
        assertNotNull(icons.get(544))
        assertNotNull(icons.get(1075))
        assertNotNull(icons.get(1, isEgg = true))

        SaveEditorHacks.enabled = true
        val save = NdsArt.readSaveTables(path)!!
        assertEquals(Gen4Layout.HEARTFELT, save.layout)
        assertFalse(save.hgEngine)
        assertEquals("hgreloaded", save.family)
        assertEquals(1363, save.lastSpecies)
        assertTrue(33 in save.learnable(1, 5))
        assertTrue(save.abilities(133).isNotEmpty())

        val dir = kotlin.io.path.createTempDirectory("hgreloaded-art").toFile()
        val prevDir = NdsArt.dir
        try {
            NdsArt.names = names
            assertTrue(NdsArt.extractTo(path, dir.toOkioPath()))
            assertFalse(NdsArt.extractTo(path, dir.toOkioPath()))
            NdsArt.dir = dir.toOkioPath()
            assertTrue(File(dir, "${NdsArt.HGRELOADED_ICONS}/1075.png").isFile)
            assertTrue(File(dir, "${NdsArt.HGRELOADED_FRONT}/1075.png").isFile)
            assertEquals(POKEDEX_HGRELOADED.speciesCount, HgReloaded.LAST_NATIONAL_SPECIES + 1)
            assertNotNull(PokedexSource.entry(POKEDEX_HGRELOADED, 1025))
            assertTrue(Gen4Dex.levelUp(GEN4_DEX_HGRELOADED, 1).orEmpty().isNotEmpty())
        } finally {
            NdsArt.dir = prevDir
            PokedexSource.romChanged()
            dir.deleteRecursively()
        }
    }
}
