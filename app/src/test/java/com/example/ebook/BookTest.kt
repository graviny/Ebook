package com.example.ebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BookTest {
    @Test
    fun parsesMetaChaptersAndSentences() {
        val book = parseBook(
            "a.txt",
            "﻿제목: 시험\r\n저자: 나\r\n\r\n#1장 시작\r\n첫 문장이다. \"대사다.\" 그가 말했다.\r\n\r\n새 문단.\r\n#2장 끝\r\n끝.",
        )
        assertEquals("시험", book.title)
        assertEquals("나", book.author)
        assertEquals(listOf("1장 시작", "2장 끝"), book.chapters.map { it.title })
        val ch = book.chapters[0]
        assertEquals(
            listOf("첫 문장이다.", "\"대사다.\"", "그가 말했다.", "새 문단."),
            ch.sentences.map { ch.body.substring(it.first, it.last + 1) },
        )
    }

    @Test
    fun bundledBooksHaveMetaAndChapters() {
        val files = File("src/main/assets/books").listFiles()!!
        assertEquals(6, files.size)
        files.forEach {
            val book = parseBook(it.name, it.readText())
            assertTrue(it.name, book.author != "작자 미상" && book.chapters.size == 3)
        }
    }
}
