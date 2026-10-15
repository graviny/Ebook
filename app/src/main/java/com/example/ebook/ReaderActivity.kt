package com.example.ebook

import android.annotation.SuppressLint
import android.os.Bundle
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.UnderlineSpan
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class ReaderActivity : AppCompatActivity() {
    private val db by lazy { AppDb.get(this) }
    private val session by lazy { Session(this) }
    private lateinit var user: User
    private lateinit var book: Book
    private var pages: List<Page> = emptyList()
    private var comments: List<Comment> = emptyList()  // 이 책에서 지금 내가 볼 수 있는 댓글 전부 (답글 포함)
    private var selected: Pair<Int, Int>? = null       // 감상 시트가 열린 문장 (챕터 번호, 문장 번호)
    private var refreshSheet: (() -> Unit)? = null     // 열려 있는 감상 시트를 다시 그리는 함수
    private var jumpTo: Pair<Int, Int>? = null         // 마이페이지에서 고른 문장 — 처음 한 번만 그리로 이동

    private lateinit var pager: ViewPager2
    private lateinit var chapterTitle: TextView
    private lateinit var pageNum: TextView
    private lateinit var pageComments: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        user = session.user ?: return finish()
        book = loadBook(this, intent.getStringExtra(EXTRA_BOOK) ?: return finish())
        jumpTo = (intent.getIntExtra(EXTRA_CHAPTER, -1) to intent.getIntExtra(EXTRA_SENTENCE, -1))
            .takeIf { (c, s) -> book.chapters.getOrNull(c)?.sentences?.getOrNull(s) != null }
        enableEdgeToEdge()
        setContentView(R.layout.activity_reader)
        findViewById<View>(R.id.main).padForSystemBars()

        pager = findViewById(R.id.pager)
        chapterTitle = findViewById(R.id.chapterTitle)
        pageNum = findViewById(R.id.pageNum)
        pageComments = findViewById(R.id.pageComments)

        pager.adapter = PageAdapter()
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = showPage(position)
        })
        // 뷰 크기가 정해지거나 바뀔 때(첫 표시, 회전 등)마다 페이지를 다시 나눈다
        pager.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) pager.post { repaginate() }
        }
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.settings).setOnClickListener { showSettings() }
        chapterTitle.setOnClickListener { showToc() }
        pageComments.setOnClickListener { showPageComments() }
        reloadComments()
    }

    // ── 페이지 ────────────────────────────────────────────

    @SuppressLint("NotifyDataSetChanged")
    private fun repaginate() {
        val probe = layoutInflater.inflate(R.layout.item_page, pager, false) as TextView
        val w = pager.width - probe.paddingLeft - probe.paddingRight
        val h = pager.height - probe.paddingTop - probe.paddingBottom
        if (w <= 0 || h <= 0) return

        // 갈 위치를 먼저 읽어둔다 (아래 갱신 중 onPageSelected가 저장 위치를 덮어쓸 수 있음)
        val (ch, off) = jumpTo?.let { (c, s) -> c to sentenceRange(c, s).first } ?: session.position(book.file)
        pages = book.chapters.flatMapIndexed { i, c -> paginate(c.body, probe, w, h).map { Page(i, it) } }
        pager.adapter?.notifyDataSetChanged()
        val target = pages.indexOfLast { it.chapter == ch && it.range.first <= off }.coerceAtLeast(0)
        pager.setCurrentItem(target, false)
        showPage(target)
        jumpTo?.let { (c, s) ->
            jumpTo = null
            if (session.commentsOn) showSentenceComments(c, s)
        }
    }

    private fun showPage(position: Int) {
        val page = pages.getOrNull(position) ?: return
        chapterTitle.text = "${book.chapters[page.chapter].title}  ▾"
        pageNum.text = "${position + 1} / ${pages.size}"
        session.savePosition(book.file, page.chapter, page.range.first)
        updateCommentButton()
    }

    private fun showToc() {
        MaterialAlertDialogBuilder(this)
            .setTitle("목차")
            .setItems(book.chapters.map { it.title }.toTypedArray()) { _, i ->
                pager.setCurrentItem(pages.indexOfFirst { it.chapter == i }, false)
            }
            .show()
    }

    private fun refreshPages() {
        pager.adapter?.notifyItemRangeChanged(0, pages.size)
    }

    // ── 댓글 데이터 ──────────────────────────────────────

    private fun reloadComments() {
        comments = if (!session.commentsOn) emptyList()
        else db.comments(book.file, user.email, session.scope)
            // txt를 고쳐서 없어진 문장에 달린 댓글은 건너뛴다
            .filter { book.chapters.getOrNull(it.chapter)?.sentences?.getOrNull(it.sentence) != null }
        refreshPages()
        updateCommentButton()
        refreshSheet?.invoke()
    }

    private fun sentenceRange(chapter: Int, sentence: Int) = book.chapters[chapter].sentences[sentence]

    private fun sentenceText(chapter: Int, sentence: Int) =
        sentenceRange(chapter, sentence).let { book.chapters[chapter].body.substring(it.first, it.last + 1) }

    /** 문장에 직접 단 댓글 (답글 제외) */
    private val topLevel get() = comments.filter { it.parent == null }

    /** 부모 댓글이 안 보이면 답글도 안 보인다 — 답글은 항상 부모 밑에서만 그린다 */
    private fun repliesOf(c: Comment) = comments.filter { it.parent == c.id }

    /** 이 페이지에 (일부라도) 보이는 문장에 달린 댓글 */
    private fun commentsOn(page: Page) = topLevel.filter {
        val r = sentenceRange(it.chapter, it.sentence)
        it.chapter == page.chapter && r.first <= page.range.last && r.last >= page.range.first
    }

    private fun updateCommentButton() {
        pageComments.isVisible = session.commentsOn
        pageComments.text = pages.getOrNull(pager.currentItem)?.let { commentsOn(it).size.toString() } ?: "0"
    }

    // ── 감상 시트 ────────────────────────────────────────

    private fun onSentenceTap(page: Page, localOffset: Int) {
        if (!session.commentsOn) return  // 댓글 기능을 끄면 책만 읽는다
        // 시트는 하나만. 느린 기기에서 시트가 화면에 뜨기 전에 들어온 탭이 시트를 겹겹이 쌓지 않게
        if (refreshSheet != null) return
        val offset = page.range.first + localOffset
        val sentence = book.chapters[page.chapter].sentences.indexOfFirst { offset in it }
        if (sentence >= 0) showSentenceComments(page.chapter, sentence)
    }

    private fun showSentenceComments(chapter: Int, sentence: Int) {
        selected = chapter to sentence
        refreshPages()
        openSheet(
            title = "문장 감상",
            onWrite = { compose(chapter, sentence) },
            onDismiss = {
                selected = null
                refreshPages()
            },
        ) { _, list, subtitle ->
            val threads = topLevel.filter { it.chapter == chapter && it.sentence == sentence }
            subtitle.text = "${book.chapters[chapter].title} · 감상 ${threads.size}개"
            list.addView(quoteView(list, chapter, sentence))
            if (threads.isEmpty()) list.addView(emptyView("아직 남긴 감상이 없어요.\n이 문장에 첫 감상을 남겨 보세요."))
            threads.forEach { addThread(list, it) }
        }
    }

    /** 문장별 감상을 페이지 단위로 모아 본다. 문장을 누르면 그 문장의 감상 시트로 */
    private fun showPageComments() {
        if (refreshSheet != null) return  // 버튼을 연달아 눌러도 시트는 하나만
        val page = pages.getOrNull(pager.currentItem) ?: return
        val pageNo = pager.currentItem + 1
        openSheet(title = "이 페이지의 감상") { sheet, list, subtitle ->
            val threads = commentsOn(page)
            subtitle.text = "${pageNo}쪽 · 감상 ${threads.size}개 · 문장을 누르면 감상을 남길 수 있어요"
            if (threads.isEmpty()) list.addView(emptyView("이 페이지에는 아직 감상이 없어요.\n본문의 문장을 눌러 감상을 남겨 보세요."))
            threads.groupBy { it.sentence }.toSortedMap().forEach { (sentence, cs) ->
                list.addView(quoteView(list, page.chapter, sentence).apply {
                    setOnClickListener {
                        sheet.dismiss()
                        showSentenceComments(page.chapter, sentence)
                    }
                })
                cs.forEach { addThread(list, it) }
            }
        }
    }

    /** render는 시트 내용을 그린다. 댓글이 바뀌면 reloadComments()가 다시 부른다 */
    private fun openSheet(
        title: String,
        onWrite: (() -> Unit)? = null,
        onDismiss: () -> Unit = {},
        render: (sheet: BottomSheetDialog, list: LinearLayout, subtitle: TextView) -> Unit,
    ) {
        val v = layoutInflater.inflate(R.layout.sheet_comments, null)
        val sheet = BottomSheetDialog(this)
        val list = v.findViewById<LinearLayout>(R.id.list)
        val subtitle = v.findViewById<TextView>(R.id.sheetSubtitle)
        v.findViewById<TextView>(R.id.sheetTitle).text = title
        v.findViewById<View>(R.id.write).apply {
            isVisible = onWrite != null
            setOnClickListener { onWrite?.invoke() }
        }
        val refresh = {
            list.removeAllViews()
            render(sheet, list, subtitle)
        }
        refreshSheet = refresh
        refresh()
        sheet.setContentView(v)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        sheet.setOnDismissListener {
            // 이 시트를 닫으면서 다른 시트를 열었을 수 있으니, 내 것일 때만 비운다
            if (refreshSheet === refresh) refreshSheet = null
            onDismiss()
        }
        sheet.show()
    }

    private fun quoteView(parent: ViewGroup, chapter: Int, sentence: Int): View =
        layoutInflater.inflate(R.layout.item_quote, parent, false).apply {
            findViewById<TextView>(R.id.quote).text = sentenceText(chapter, sentence)
        }

    private fun emptyView(message: String) = TextView(this).apply {
        text = message
        gravity = Gravity.CENTER
        setTextColor(getColor(R.color.ink_muted))
        val pad = (32 * resources.displayMetrics.density).toInt()
        setPadding(0, pad, 0, pad)
    }

    private fun addThread(list: LinearLayout, c: Comment) {
        list.addView(commentView(list, c, isReply = false))
        repliesOf(c).forEach { list.addView(commentView(list, it, isReply = true)) }
    }

    private fun commentView(parent: ViewGroup, c: Comment, isReply: Boolean): View {
        val v = layoutInflater.inflate(R.layout.item_comment, parent, false)
        val mine = c.author == user.email
        v.findViewById<View>(R.id.replyBar).isVisible = isReply
        v.findViewById<TextView>(R.id.author).text = if (mine) "${c.authorName} (나)" else c.authorName
        v.findViewById<TextView>(R.id.badge).apply {
            isVisible = mine
            text = if (c.isPublic) "전체 공개" else "나만 보기"
        }
        v.findViewById<TextView>(R.id.time).text = c.timeText()
        v.findViewById<TextView>(R.id.body).text = c.text
        // 답글에는 답글을 달 수 없다 (한 단계까지만)
        v.findViewById<View>(R.id.reply).apply {
            isVisible = !isReply
            setOnClickListener { compose(c.chapter, c.sentence, parent = c) }
        }
        v.findViewById<View>(R.id.edit).apply {
            isVisible = mine
            setOnClickListener { compose(c.chapter, c.sentence, editing = c) }
        }
        v.findViewById<View>(R.id.delete).apply {
            isVisible = mine
            setOnClickListener { confirmDelete(c) }
        }
        v.findViewById<View>(R.id.actions).isVisible = !isReply || mine
        return v
    }

    /** 감상 쓰기 창. parent가 있으면 답글, editing이 있으면 수정 */
    private fun compose(chapter: Int, sentence: Int, parent: Comment? = null, editing: Comment? = null) {
        val v = layoutInflater.inflate(R.layout.dialog_compose, null)
        val inputLayout = v.findViewById<TextInputLayout>(R.id.inputLayout)
        val input = v.findViewById<TextInputEditText>(R.id.input)
        val visibility = v.findViewById<MaterialButtonToggleGroup>(R.id.visibility)

        inputLayout.hint = if (parent != null) "${parent.authorName}님에게 답글" else "이 문장에 대한 감상"
        input.setText(editing?.text)
        input.setSelection(input.length())
        // 기본은 나만 보기. 다른 사람 댓글에 다는 답글은 그 사람이 볼 수 있게 전체 공개
        val isPublic = editing?.isPublic ?: (parent != null && parent.author != user.email)
        visibility.check(if (isPublic) R.id.publicBtn else R.id.privateBtn)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(
                when {
                    editing != null -> "감상 수정"
                    parent != null -> "답글 남기기"
                    else -> "감상 남기기"
                }
            )
            .setView(v)
            .setNegativeButton("취소", null)
            .setPositiveButton(if (editing != null) "수정" else "등록", null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
        // 기본 동작(누르면 바로 닫힘) 대신, 내용이 비어 있으면 닫지 않는다
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = input.text.toString().trim()
            if (text.isEmpty()) {
                inputLayout.error = "내용을 입력해 주세요"
                return@setOnClickListener
            }
            val shared = visibility.checkedButtonId == R.id.publicBtn
            if (editing != null) db.updateComment(editing.id, user.email, text, shared)
            else db.addComment(book.file, chapter, sentence, parent?.id, user.email, text, shared)
            dialog.dismiss()
            reloadComments()
        }
    }

    private fun confirmDelete(c: Comment) {
        MaterialAlertDialogBuilder(this)
            .setTitle(if (c.parent == null) "감상을 삭제할까요?" else "답글을 삭제할까요?")
            .setMessage(if (c.parent == null) "달린 답글도 함께 삭제돼요." else "삭제하면 되돌릴 수 없어요.")
            .setNegativeButton("취소", null)
            .setPositiveButton("삭제") { _, _ ->
                db.deleteComment(c.id, user.email)
                reloadComments()
            }
            .show()
    }

    // ── 설정 ──────────────────────────────────────────────

    private fun showSettings() {
        val v = layoutInflater.inflate(R.layout.sheet_settings, null)
        val commentsSwitch = v.findViewById<MaterialSwitch>(R.id.commentsSwitch)
        val scopeGroup = v.findViewById<RadioGroup>(R.id.scopeGroup)

        // 보기 범위: 내 감상만 / 내가 들어간 독서모임마다 하나씩 / 모든 독자
        val clubs = db.clubsOf(user.email)
        val choices = listOf(Scope.Mine to "내 감상만") +
            clubs.map { Scope.Club(it.id) to "독서모임 · ${it.name} (${it.members.size}명)" } +
            (Scope.Everyone to "모든 독자")
        val ids = choices.associate { (scope, label) ->
            val radio = MaterialRadioButton(this).apply {
                id = View.generateViewId()
                text = label
                textSize = 15f
                minHeight = (48 * resources.displayMetrics.density).toInt()
            }
            scopeGroup.addView(radio)
            radio.id to scope
        }
        scopeGroup.check(ids.entries.firstOrNull { it.value == session.scope }?.key ?: ids.keys.first())
        v.findViewById<View>(R.id.clubHint).isVisible = clubs.isEmpty()

        fun enableScope(on: Boolean) = scopeGroup.children.forEach { it.isEnabled = on }
        commentsSwitch.isChecked = session.commentsOn
        enableScope(session.commentsOn)
        commentsSwitch.setOnCheckedChangeListener { _, on ->
            session.commentsOn = on
            enableScope(on)
            reloadComments()
        }
        scopeGroup.setOnCheckedChangeListener { _, id ->
            session.scope = ids.getValue(id)
            reloadComments()
        }
        BottomSheetDialog(this).apply { setContentView(v) }.show()
    }

    private inner class PageAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = pages.size

        @SuppressLint("ClickableViewAccessibility")
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val tv = layoutInflater.inflate(R.layout.item_page, parent, false) as TextView
            val holder = object : RecyclerView.ViewHolder(tv) {}
            // 누른 자리에서 그대로 뗀 "탭"만 문장 선택. ViewPager2는 가로 스와이프만 가로채므로
            // 세로로 끄는 동작(에뮬레이터의 마우스 휠·드래그 포함)도 여기까지 오는데, 그건 탭이 아니라서 무시된다
            val taps = GestureDetector(this@ReaderActivity, object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) tv.offsetAt(e.x, e.y)?.let { onSentenceTap(pages[pos], it) }
                    return true
                }
            }).apply { setIsLongpressEnabled(false) }  // 천천히 눌렀다 떼도 탭으로 인정
            tv.setOnTouchListener { _, e ->
                taps.onTouchEvent(e)
                true
            }
            return holder
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val page = pages[position]
            val ch = book.chapters[page.chapter]
            val text = SpannableString(ch.body.subSequence(page.range.first, page.range.last + 1))
            fun mark(r: IntRange, span: Any) {
                // 문장이 페이지 경계에 걸쳐 있으면 이 페이지에 보이는 부분만
                val start = maxOf(r.first, page.range.first) - page.range.first
                val end = minOf(r.last, page.range.last) + 1 - page.range.first
                if (start < end) text.setSpan(span, start, end, 0)
            }
            // 감상이 달린 문장은 밑줄, 시트가 열린 문장은 배경색
            topLevel.filter { it.chapter == page.chapter }.map { it.sentence }.distinct()
                .forEach { mark(ch.sentences[it], UnderlineSpan()) }
            selected?.let { (c, s) ->
                if (c == page.chapter) mark(ch.sentences[s], BackgroundColorSpan(getColor(R.color.highlight)))
            }
            (holder.itemView as TextView).text = text
        }
    }

    companion object {
        const val EXTRA_BOOK = "book"
        const val EXTRA_CHAPTER = "chapter"    // 선택: 이 문장으로 바로 이동해 감상 시트를 연다
        const val EXTRA_SENTENCE = "sentence"
    }
}

/** 글자 위를 탭했으면 그 글자 위치, 여백(줄 끝 뒤, 마지막 줄 아래)이면 null */
private fun TextView.offsetAt(x: Float, y: Float): Int? {
    val layout = layout ?: return null
    val ly = y.toInt() - totalPaddingTop
    val lx = x - totalPaddingLeft
    if (ly < 0 || ly > layout.height) return null
    val line = layout.getLineForVertical(ly)
    if (lx < layout.getLineLeft(line) || lx > layout.getLineRight(line)) return null
    return layout.getOffsetForHorizontal(line, lx)
}
