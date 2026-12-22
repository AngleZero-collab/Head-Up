package com.google.mediapipe.examples.poselandmarker

import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Test

class PostureSyncSchedulerTest {
    @Test fun usbDebugServerDoesNotRequireWifi() {
        assertEquals(NetworkType.NOT_REQUIRED,
            PostureSyncScheduler.syncNetworkType(true, "http://127.0.0.1:8000/"))
    }

    @Test fun otherBuildsStillWaitForUnmeteredNetwork() {
        assertEquals(NetworkType.UNMETERED,
            PostureSyncScheduler.syncNetworkType(false, "http://127.0.0.1:8000/"))
        for (url in listOf("https://example.org/", "http://10.0.2.2:8000/", "http://127.0.0.1.example.org/")) {
            assertEquals(NetworkType.UNMETERED, PostureSyncScheduler.syncNetworkType(true, url))
        }
    }
}
