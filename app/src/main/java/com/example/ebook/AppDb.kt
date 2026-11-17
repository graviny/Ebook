package com.example.ebook

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Random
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

/** 독서모임. 초대 코드를 아는 사람이 멤버로 들어온다 */
data class Club(val id: Long, val name: String, val code: String, val members: List<User>)

/** 읽기 설정: 감상을 누구 것까지 볼지. 다른 사람 것은 언제나 "전체 공개" 감상만 보인다 */
sealed class Scope {
    data object Mine : Scope()                    // 내 감상만
    data class Club(val id: Long) : Scope()       // 이 독서모임 멤버 + 나
    data object Everyone : Scope()                // 모든 독자 + 나

    /** 설정 저장용 문자열 */
    fun encode() = when (this) {
        Mine -> "mine"
        Everyone -> "everyone"
        is Club -> "club:$id"
    }

    companion object {
        fun decode(s: String?): Scope = when {
            s == "everyone" -> Everyone
            s != null && s.startsWith("club:") -> s.removePrefix("club:").toLongOrNull()?.let(::Club) ?: Mine
            else -> Mine
        }
    }
}

/** 6자리 초대 코드. 헷갈리는 0/O, 1/I는 뺐다 */
fun newInviteCode(random: Random = SecureRandom()): String {
    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    return String(CharArray(6) { chars[random.nextInt(chars.length)] })
}

/**
 * 서버 대신 기기 안 SQLite에 회원, 댓글, 독서모임을 저장한다.
 * "전체 공개"와 "초대 코드로 참여"는 이 기기의 다른 계정끼리 — 나중에 서버로 옮기면 이 클래스만 바꾸면 된다.
 */
class AppDb private constructor(context: Context) : SQLiteOpenHelper(context, "ebook.db", null, 2) {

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
        createClubTables(db)
    }

    /** 버전 1(독서모임 이전) DB는 회원·댓글을 그대로 두고 모임 테이블만 더한다 */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createClubTables(db)
    }

    private fun createClubTables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE clubs(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                code TEXT NOT NULL UNIQUE,
                created INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE club_members(
                club_id INTEGER NOT NULL REFERENCES clubs(id) ON DELETE CASCADE,
                email TEXT NOT NULL REFERENCES users(email),
                joined INTEGER NOT NULL,
                PRIMARY KEY (club_id, email))"""
        )
    }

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

    /** viewer가 볼 수 있는 댓글: 내 댓글 전부 + scope 안 사람들의 전체 공개 댓글 */
    fun comments(book: String, viewer: String, scope: Scope): List<Comment> = when (scope) {
        Scope.Mine -> query("WHERE c.book = ? AND c.author = ? ORDER BY c.created", book, viewer)
        Scope.Everyone -> query("WHERE c.book = ? AND (c.author = ? OR c.public = 1) ORDER BY c.created", book, viewer)
        is Scope.Club -> query(
            """WHERE c.book = ? AND (c.author = ? OR (c.public = 1 AND
                   c.author IN (SELECT email FROM club_members WHERE club_id = ?))) ORDER BY c.created""",
            book, viewer, scope.id.toString(),
        )
    }

    /** 마이페이지: 내가 쓴 감상과 답글 전부, 최근 것부터 */
    fun commentsBy(author: String): List<Comment> =
        query("WHERE c.author = ? ORDER BY c.created DESC", author)

    private fun query(where: String, vararg args: String): List<Comment> =
        readableDatabase.rawQuery(
            """SELECT c.id, c.book, c.chapter, c.sentence, c.parent, c.author, u.name, c.text, c.public, c.created, c.edited
               FROM comments c JOIN users u ON u.email = c.author $where""",
            args,
        ).use { c -> buildList { while (c.moveToNext()) add(c.toComment()) } }

    fun addComment(book: String, chapter: Int, sentence: Int, parent: Long?, author: String, text: String, isPublic: Boolean): Long =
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

    // ── 독서모임 ──────────────────────────────────────────

    /** 모임을 만들고 만든 사람을 첫 멤버로 넣는다. 초대 코드가 겹치면 다시 뽑는다 */
    fun createClub(name: String, creator: String): Club {
        val id = generateSequence {
            writableDatabase.insert("clubs", null, ContentValues().apply {
                put("name", name)
                put("code", newInviteCode())
                put("created", System.currentTimeMillis())
            })
        }.take(5).firstOrNull { it != -1L } ?: error("초대 코드를 만들지 못했어요")
        addMember(id, creator)
        return clubs("WHERE c.id = ?", id.toString()).single()
    }

    fun clubByCode(code: String): Club? = clubs("WHERE c.code = ?", code).firstOrNull()

    /** 내가 들어가 있는 모임, 최근에 들어간 것부터 */
    fun clubsOf(email: String): List<Club> = clubs(
        "JOIN club_members m ON m.club_id = c.id WHERE m.email = ? ORDER BY m.joined DESC", email,
    )

    fun addMember(clubId: Long, email: String) {
        writableDatabase.insert("club_members", null, ContentValues().apply {
            put("club_id", clubId)
            put("email", email)
            put("joined", System.currentTimeMillis())
        })
    }

    /** 마지막 멤버가 나가면 모임도 지운다 */
    fun leaveClub(clubId: Long, email: String) {
        val db = writableDatabase
        db.delete("club_members", "club_id = ? AND email = ?", arrayOf(clubId.toString(), email))
        db.delete("clubs", "id = ? AND NOT EXISTS (SELECT 1 FROM club_members WHERE club_id = ?)",
            arrayOf(clubId.toString(), clubId.toString()))
    }

    private fun clubs(where: String, vararg args: String): List<Club> =
        readableDatabase.rawQuery("SELECT c.id, c.name, c.code FROM clubs c $where", args).use { c ->
            buildList { while (c.moveToNext()) add(Club(c.getLong(0), c.getString(1), c.getString(2), members(c.getLong(0)))) }
        }

    private fun members(clubId: Long): List<User> =
        readableDatabase.rawQuery(
            "SELECT u.email, u.name FROM club_members m JOIN users u ON u.email = m.email WHERE m.club_id = ? ORDER BY m.joined",
            arrayOf(clubId.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(User(c.getString(0), c.getString(1))) } }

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
