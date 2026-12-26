package com.storyweaver.app.world

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BackgroundIndexTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun manifestAndScannedImagesRespectChapterScopeAndPriority() {
        val root = temp.newFolder("world")
        fun file(path: String): File = File(root, path).apply { parentFile?.mkdirs(); writeText("test") }
        val dock = file("art/01.webp").canonicalPath
        val station = file("art/other-scenes/007_车站.JPG").canonicalPath
        val cover = file("covers/默认.png").canonicalPath
        file("members/npc/images/avatar.png")
        temp.newFile("outside.png")
        file("manifest.json").writeText("""
            {"world":{"cover":"covers/默认.png"},
             "scenes":[{"id":"pier","name":"码头","location":"港口","image":"art/01.webp"},
                       {"name":"非法路径","image":"../outside.png"}],
             "chapters":[{"volume":"一","title":"启程","background":"pier"}]}
        """.trimIndent())
        val index = buildBackgroundIndex(root)
        assertEquals(setOf(dock, station, cover), index.images.keys)
        assertEquals(station, index.match(listOf("离开港口", "抵达车站")))
        assertEquals(dock, index.match(listOf("离开车站，走进码头")))
        assertEquals(dock, index.resolve("一/启程", station, "手动", true))
        assertEquals(station, index.resolve("二/启程", station, "手动", true))
        assertNull(index.match(listOf("他们没有说话")))
        assertEquals(cover, index.resolve(null, null, "手动", true))
        assertEquals("手动", index.resolve("一/启程", dock, "手动", false))
    }

    @Test fun avatarOnlyPackageFallsBackToManualBackground() {
        val root = temp.newFolder("avatars-only")
        val avatar = File(root, "members/路人/avatar.jpg")
        avatar.parentFile?.mkdirs()
        avatar.writeText("test")
        val index = buildBackgroundIndex(root)
        assertTrue(index.images.isEmpty())
        assertEquals("手动", index.resolve(null, null, "手动", true))
    }
}
