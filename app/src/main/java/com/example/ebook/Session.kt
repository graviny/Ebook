package com.example.ebook

import android.content.Context
import android.text.format.DateUtils
import android.view.View
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** 로그인한 사용자, 그리고 사용자별 설정과 읽던 위치 (기기 안 SharedPreferences) */
class Session(context: Context) {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private val db = AppDb.get(context)
    private val email get() = prefs.getString("email", null)

    val user: User? get() = email?.let { db.user(it) }

    fun login(user: User) = prefs.edit { putString("email", user.email) }

    fun logout() = prefs.edit { remove("email") }

    /** 댓글 기능 전체. 끄면 책만 읽는다 (개인 독서) */
    var commentsOn: Boolean
        get() = prefs.getBoolean("$email.commentsOn", true)
        set(on) = prefs.edit { putBoolean("$email.commentsOn", on) }

    /** 누구의 감상까지 볼지: 내 감상만(기본, 스포일러 방지) / 독서모임 / 모든 독자 */
    var scope: Scope
        get() = Scope.decode(prefs.getString("$email.scope", null))
        set(s) = prefs.edit { putString("$email.scope", s.encode()) }

    /** 이어 읽기: 페이지 번호가 아니라 (챕터, 글자 위치) */
    fun position(book: String) =
        prefs.getInt("$email.$book.chapter", 0) to prefs.getInt("$email.$book.offset", 0)

    fun savePosition(book: String, chapter: Int, offset: Int) = prefs.edit {
        putInt("$email.$book.chapter", chapter)
        putInt("$email.$book.offset", offset)
    }
}

/** edge-to-edge 화면에서 상태바·내비게이션바·키보드에 내용이 가리지 않게 여백을 준다 */
fun View.padForSystemBars() = ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
    val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
    insets
}

/** 댓글 시각: "방금", "3분 전", "2일 전" … (+ " · 수정됨") */
fun Comment.timeText(): String = buildString {
    val justNow = System.currentTimeMillis() - created < DateUtils.MINUTE_IN_MILLIS
    append(if (justNow) "방금" else DateUtils.getRelativeTimeSpanString(created))
    if (edited) append(" · 수정됨")
}
