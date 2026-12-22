package com.quillandcell.orbitden.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalLaunchTest {
    @Test fun sharedStoragePathsMapToStorageProviderIds() {
        assertEquals("primary:ROMs/discs/Game.chd", ExternalLaunch.pathToDocId("/storage/emulated/0/ROMs/discs/Game.chd"))
        assertEquals("primary:ROMs/Game.cue", ExternalLaunch.pathToDocId("/sdcard//ROMs/Game.cue"))
        assertEquals("1A2B-3C4D:discs/Game.m3u", ExternalLaunch.pathToDocId("/storage/1A2B-3C4D/discs/Game.m3u"))
        assertNull(ExternalLaunch.pathToDocId("/data/data/other/Game.chd"))
    }
}
