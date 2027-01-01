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

    @Test fun chapterSpecificScenesAndParagraphCuesTakeEffect() {
        val root = temp.newFolder("chapter-bgs")
        fun file(path: String): File = File(root, path).apply { parentFile?.mkdirs(); writeText("img") }
        val chDefault = file("bg/C001_开场.jpg").canonicalPath
        val rainBridge = file("cg/C001_雨夜高架桥.webp").canonicalPath
        val cinema = file("chapters/vol1/C001_电影院.png").canonicalPath
        file("chapters/vol1/C001.txt").writeText("开场\n雨夜\n电影院")
        file("manifest.json").writeText("""
            {"chapters":[
                {"id":"C001","volume":"第一卷","title":"卡塞尔之门","path":"chapters/vol1/C001.txt",
                 "bg":"bg/C001_开场.jpg",
                 "scenes":[
                     {"paragraph":2,"image":"cg/C001_雨夜高架桥.webp","keywords":["高架桥","迈巴赫"]},
                     {"paragraph":5,"image":"chapters/vol1/C001_电影院.png","keywords":["电影院"]}
                 ]}
            ]}
        """.trimIndent())
        val index = buildBackgroundIndex(root)
        val chKey = "第一卷/卡塞尔之门"
        assertEquals(chDefault, index.chapters[chKey])
        assertEquals(rainBridge, index.match(listOf("黑色的迈巴赫驶上高架桥"), sourceChapter = chKey, currentParagraphIndex = 0))
        assertEquals(cinema, index.match(listOf("毫无关键词的旁白"), sourceChapter = chKey, currentParagraphIndex = 6))
        assertEquals(rainBridge, index.resolveActive(chKey, rainBridge, null, "手动", true))
        assertEquals(chDefault, index.resolveActive(chKey, null, null, "手动", true))
    }
}
