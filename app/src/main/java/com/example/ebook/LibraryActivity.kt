package com.example.ebook

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView

/** 서재: assets/books의 책을 표지·제목·저자로 보여주고, 누르면 뷰어로 */
class LibraryActivity : AppCompatActivity() {
    private val session by lazy { Session(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val user = session.user ?: return toLogin()
        enableEdgeToEdge()
        setContentView(R.layout.activity_library)
        findViewById<View>(R.id.main).padForSystemBars()

        findViewById<TextView>(R.id.greeting).text = "${user.name}님, 오늘은 어떤 문장에 머물까요?"
        findViewById<View>(R.id.clubs).setOnClickListener {
            startActivity(Intent(this, ClubsActivity::class.java))
        }
        findViewById<View>(R.id.myPage).setOnClickListener {
            startActivity(Intent(this, MyPageActivity::class.java))
        }
        findViewById<View>(R.id.logout).setOnClickListener {
            session.logout()
            toLogin()
        }
        findViewById<RecyclerView>(R.id.books).apply {
            layoutManager = GridLayoutManager(this@LibraryActivity, 2)
            adapter = BookAdapter(loadBooks(this@LibraryActivity))
        }
    }

    private fun toLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    private inner class BookAdapter(val books: List<Book>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = books.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            object : RecyclerView.ViewHolder(layoutInflater.inflate(R.layout.item_book, parent, false)) {}

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val book = books[position]
            with(holder.itemView) {
                findViewById<MaterialCardView>(R.id.cover).setCardBackgroundColor(COVERS[position % COVERS.size])
                findViewById<TextView>(R.id.coverTitle).text = book.title
                findViewById<TextView>(R.id.coverAuthor).text = book.author
                findViewById<TextView>(R.id.title).text = book.title
                findViewById<TextView>(R.id.author).text = book.author
                setOnClickListener {
                    startActivity(
                        Intent(context, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_BOOK, book.file)
                    )
                }
            }
        }
    }

    companion object {
        /** 표지 바탕색: 잉크(#141413) 계열의 어두운 색만 돌려 쓴다 */
        private val COVERS = intArrayOf(
            0xFF141413.toInt(), 0xFF3D3929.toInt(), 0xFF2B3A3A.toInt(),
            0xFF4A3B33.toInt(), 0xFF33363F.toInt(), 0xFF5B4636.toInt(),
        )
    }
}
