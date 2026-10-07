package com.example.ebook

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class User(val email: String, val name: String)

/** parent가 null이면 문장에 단 댓글, 아니면 그 댓글에 단 답글 (답글의 답글은 없음) */
data class Comment(
    val id: Long,
    val book: String,
    val chapter: Int,
    val sentence: Int,
    val parent: Long?,
    val author: String,
    val authorName: String,
    val text: String,
    val isPublic: Boolean,
    val created: Long,
    val edited: Boolean,
)

/**
 * 서버 대신 기기 안 SQLite에 회원과 댓글을 저장한다.
 * "전체 공개"는 이 기기의 다른 계정에게 보이는 것 — 나중에 서버로 옮기면 이 클래스만 바꾸면 된다.
 */
class AppDb private constructor(context: Context) : SQLiteOpenHelper(context, "ebook.db", null, 1) {

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE users(
                email TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                salt BLOB NOT NULL,
                hash BLOB NOT NULL)"""
        )
        // 댓글을 지우면 달린 답글도 DB가 같이 지운다 (ON DELETE CASCADE)
        db.execSQL(
            """CREATE TABLE comments(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                book TEXT NOT NULL,
                chapter INTEGER NOT NULL,
                sentence INTEGER NOT NULL,
                parent INTEGER REFERENCES comments(id) ON DELETE CASCADE,
                author TEXT NOT NULL REFERENCES users(email),
                text TEXT NOT NULL,
                public INTEGER NOT NULL,
                created INTEGER NOT NULL,
                edited INTEGER NOT NULL DEFAULT 0)"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** 이미 가입된 이메일이면 null */
    fun signUp(email: String, name: String, password: String): User? {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val row = ContentValues().apply {
            put("email", email)
            put("name", name)
            put("salt", salt)
            put("hash", hash(password, salt))
        }
        return if (writableDatabase.insert("users", null, row) == -1L) null else User(email, name)
    }

    /** 이메일이 없거나 비밀번호가 틀리면 null */
    fun login(email: String, password: String): User? =
        readableDatabase.rawQuery("SELECT name, salt, hash FROM users WHERE email = ?", arrayOf(email)).use {
            if (it.moveToFirst() && MessageDigest.isEqual(hash(password, it.getBlob(1)), it.getBlob(2))) {
                User(email, it.getString(0))
            } else null
        }

    fun user(email: String): User? =
        readableDatabase.rawQuery("SELECT name FROM users WHERE email = ?", arrayOf(email)).use {
            if (it.moveToFirst()) User(email, it.getString(0)) else null
        }

    /** viewer가 볼 수 있는 댓글: 내 댓글 전부 + (showOthers면) 다른 사람의 전체 공개 댓글 */
    fun comments(book: String, viewer: String, showOthers: Boolean): List<Comment> = query(
        "WHERE c.book = ? AND (c.author = ? OR (c.public = 1 AND ? = '1')) ORDER BY c.created",
        book, viewer, if (showOthers) "1" else "0",
    )

    /** 마이페이지: 내가 쓴 감상과 답글 전부, 최근 것부터 */
    fun commentsBy(author: String): List<Comment> =
        query("WHERE c.author = ? ORDER BY c.created DESC", author)

    private fun query(where: String, vararg args: String): List<Comment> =
        readableDatabase.rawQuery(
            """SELECT c.id, c.book, c.chapter, c.sentence, c.parent, c.author, u.name, c.text, c.public, c.created, c.edited
               FROM comments c JOIN users u ON u.email = c.author $where""",
            args,
        ).use { c -> buildList { while (c.moveToNext()) add(c.toComment()) } }

    fun addComment(book: String, chapter: Int, sentence: Int, parent: Long?, author: String, text: String, isPublic: Boolean) {
        writableDatabase.insert("comments", null, ContentValues().apply {
            put("book", book)
            put("chapter", chapter)
            put("sentence", sentence)
            put("parent", parent)
            put("author", author)
            put("text", text)
            put("public", isPublic)
            put("created", System.currentTimeMillis())
        })
    }

    // 수정·삭제는 WHERE author = ? 로 본인 댓글만 바뀐다

    fun updateComment(id: Long, author: String, text: String, isPublic: Boolean) {
        val row = ContentValues().apply {
            put("text", text)
            put("public", isPublic)
            put("edited", 1)
        }
        writableDatabase.update("comments", row, "id = ? AND author = ?", arrayOf(id.toString(), author))
    }

    fun deleteComment(id: Long, author: String) {
        writableDatabase.delete("comments", "id = ? AND author = ?", arrayOf(id.toString(), author))
    }

    private fun Cursor.toComment() = Comment(
        id = getLong(0),
        book = getString(1),
        chapter = getInt(2),
        sentence = getInt(3),
        parent = if (isNull(4)) null else getLong(4),
        author = getString(5),
        authorName = getString(6),
        text = getString(7),
        isPublic = getInt(8) == 1,
        created = getLong(9),
        edited = getInt(10) == 1,
    )

    companion object {
        private var instance: AppDb? = null

        fun get(context: Context): AppDb =
            instance ?: AppDb(context.applicationContext).also { instance = it }

        /** 비밀번호는 그대로 저장하지 않고 salt를 섞은 PBKDF2 해시만 저장 */
        private fun hash(password: String, salt: ByteArray): ByteArray =
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                .generateSecret(PBEKeySpec(password.toCharArray(), salt, 10_000, 256)).encoded
    }
}
