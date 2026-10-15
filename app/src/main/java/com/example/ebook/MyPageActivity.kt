package com.example.ebook

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible

/** 마이페이지: 내가 남긴 감상·답글을 책별로 모아 보고, 누르면 그 문장으로 이동 */
class MyPageActivity : AppCompatActivity() {
    private val db by lazy { AppDb.get(this) }
    private val session by lazy { Session(this) }
    private val books by lazy { loadBooks(this).associateBy { it.file } }
    private lateinit var user: User

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        user = session.user ?: return finish()
        enableEdgeToEdge()
        setContentView(R.layout.activity_mypage)
        findViewById<View>(R.id.main).padForSystemBars()
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<TextView>(R.id.name).text = user.name
        findViewById<TextView>(R.id.email).text = user.email
    }

    // 책에서 감상을 고치거나 지우고 돌아올 수 있으니 화면에 올 때마다 다시 그린다
    override fun onResume() {
        super.onResume()
        // 책 txt가 바뀌어 문장이 없어진 감상은 책에서처럼 건너뛴다
        val mine = db.commentsBy(user.email).filter { sentenceText(it) != null }
        // 지금 읽기 설정(보기 범위)으로 책에서 보이는 댓글 — 리더와 같은 조회를 쓴다
        val scope = session.scope
        val visible = mine.map { it.book }.distinct()
            .flatMap { db.comments(it, user.email, scope) }.map { it.id }.toSet()
        findViewById<TextView>(R.id.stats).text =
            "감상 ${mine.count { it.parent == null }}개 · 답글 ${mine.count { it.parent != null }}개"
        findViewById<View>(R.id.empty).isVisible = mine.isEmpty()

        val list = findViewById<LinearLayout>(R.id.list)
        list.removeAllViews()
        // 최근에 감상을 남긴 책부터
        mine.groupBy { it.book }.forEach { (file, comments) ->
            list.addView(TextView(this, null, 0, R.style.Text_Ebook_Section).apply { text = books.getValue(file).title })
            comments.forEach {
                // 남의 감상에 단 답글은 보기 범위 밖이면 원래 감상째 책에서 안 보인다
                val hidden = it.parent != null && it.parent !in visible
                list.addView(itemView(list, it, hidden))
            }
        }
    }

    private fun sentenceText(c: Comment): String? {
        val chapter = books[c.book]?.chapters?.getOrNull(c.chapter) ?: return null
        val r = chapter.sentences.getOrNull(c.sentence) ?: return null
        return chapter.body.substring(r.first, r.last + 1)
    }

    private fun itemView(parent: ViewGroup, c: Comment, hidden: Boolean): View =
        layoutInflater.inflate(R.layout.item_my_comment, parent, false).apply {
            findViewById<TextView>(R.id.quote).text = sentenceText(c)
            findViewById<TextView>(R.id.body).text = c.text
            findViewById<TextView>(R.id.badge).text = if (c.isPublic) "전체 공개" else "나만 보기"
            findViewById<TextView>(R.id.meta).text = listOfNotNull(
                books.getValue(c.book).chapters[c.chapter].title,
                if (c.parent != null) "답글" else null,
                c.timeText(),
            ).joinToString(" · ")
            findViewById<View>(R.id.hint).isVisible = hidden
            setOnClickListener {
                startActivity(
                    Intent(context, ReaderActivity::class.java)
                        .putExtra(ReaderActivity.EXTRA_BOOK, c.book)
                        .putExtra(ReaderActivity.EXTRA_CHAPTER, c.chapter)
                        .putExtra(ReaderActivity.EXTRA_SENTENCE, c.sentence)
                )
            }
        }
}
