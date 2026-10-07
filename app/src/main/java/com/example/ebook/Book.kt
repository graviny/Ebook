package com.example.ebook

import android.content.Context
import android.os.Build
import android.text.StaticLayout
import android.widget.TextView
import java.text.BreakIterator
import java.util.Locale

/** file(assets/books 안의 파일 이름)이 책의 id — 댓글과 읽던 위치가 이 값으로 저장된다 */
data class Book(val file: String, val title: String, val author: String, val chapters: List<Chapter>)

data class Chapter(val title: String, val body: String, val sentences: List<IntRange>)

/** 한 화면에 보이는 범위. range는 해당 챕터 body 안의 글자 위치 */
data class Page(val chapter: Int, val range: IntRange)

/**
 * txt 규칙 (UTF-8로 저장):
 *   제목: 책 제목      ← 첫 '#' 위의 "키: 값" 줄은 책 정보
 *   저자: 지은이
 *   #1장 챕터 제목     ← '#'으로 시작하는 줄이 챕터 제목, 그 아래가 본문
 */
fun parseBook(file: String, raw: String): Book {
    val parts = raw.removePrefix("﻿").replace("\r\n", "\n").split(Regex("(?m)^#"))
    val meta = parts.first().lines().filter { ':' in it }
        .associate { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
    val chapters = parts.drop(1).filter { it.isNotBlank() }.map {
        val body = it.substringAfter('\n', "").trim()
        Chapter(it.substringBefore('\n').trim(), body, sentences(body))
    }
    return Book(file, meta["제목"] ?: file.removeSuffix(".txt"), meta["저자"] ?: "작자 미상", chapters)
}

fun loadBook(context: Context, file: String): Book =
    parseBook(file, context.assets.open("books/$file").bufferedReader().use { it.readText() })

/** assets/books에 txt를 넣기만 하면 서재에 나타난다 */
fun loadBooks(context: Context): List<Book> =
    context.assets.list("books").orEmpty().filter { it.endsWith(".txt") }
        .map { loadBook(context, it) }.sortedBy { it.title }

/** 문장 범위 목록. 댓글은 (챕터 번호, 문장 번호)에 단다 — 페이지 번호는 기기마다 달라지므로 쓰지 않음 */
fun sentences(text: String): List<IntRange> {
    val it = BreakIterator.getSentenceInstance(Locale.KOREAN).apply { setText(text) }
    val out = mutableListOf<IntRange>()
    var start = it.first()
    var end = it.next()
    while (end != BreakIterator.DONE) {
        var e = end
        while (e > start && text[e - 1].isWhitespace()) e--  // 끝의 공백/줄바꿈은 문장에서 제외
        if (e > start) out += start until e
        start = end
        end = it.next()
    }
    return out
}

/** tv와 똑같은 설정으로 줄바꿈을 계산해 height만큼씩 잘라 페이지를 만든다 */
fun paginate(text: CharSequence, tv: TextView, width: Int, height: Int): List<IntRange> {
    val builder = StaticLayout.Builder.obtain(text, 0, text.length, tv.paint, width)
        .setLineSpacing(tv.lineSpacingExtra, tv.lineSpacingMultiplier)
        .setIncludePad(tv.includeFontPadding)
        .setBreakStrategy(tv.breakStrategy)
        .setHyphenationFrequency(tv.hyphenationFrequency)
    if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(tv.isFallbackLineSpacing)
    val layout = builder.build()

    val pages = mutableListOf<IntRange>()
    var line = 0
    while (line < layout.lineCount) {
        val top = layout.getLineTop(line)
        var last = layout.getLineForVertical(top + height)
        if (layout.getLineBottom(last) > top + height) last--  // 잘리는 줄은 다음 페이지로
        if (last < line) last = line
        pages += layout.getLineStart(line) until layout.getLineEnd(last)
        line = last + 1
    }
    return pages
}
