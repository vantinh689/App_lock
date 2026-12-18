package com.kidguard.app.core.system.receiver

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class BootManifestTest {
    @Test fun storageBackedReceiverOnlyRunsAfterUnlock() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val android = "http://schemas.android.com/apk/res/android"
        val receivers = document.getElementsByTagName("receiver")
        val receiver = (0 until receivers.length).map { receivers.item(it) }
            .map { it as org.w3c.dom.Element }
            .single { it.getAttributeNS(android, "name").endsWith(".BootCompletedReceiver") }
        assertNotEquals("true", receiver.getAttributeNS(android, "directBootAware"))
        val nodes = receiver.getElementsByTagName("action")
        val actions = (0 until nodes.length).map {
            (nodes.item(it) as org.w3c.dom.Element).getAttributeNS(android, "name")
        }.toSet()
        assertEquals(setOf("android.intent.action.BOOT_COMPLETED",
            "android.intent.action.MY_PACKAGE_REPLACED"), actions)
    }
}
