package com.example.ebook

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/** 독서모임: 만들기(초대 코드 생성), 초대 코드로 참여, 내 모임 보기·나가기 */
class ClubsActivity : AppCompatActivity() {
    private val db by lazy { AppDb.get(this) }
    private val session by lazy { Session(this) }
    private lateinit var user: User

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        user = session.user ?: return finish()
        enableEdgeToEdge()
        setContentView(R.layout.activity_clubs)
        findViewById<View>(R.id.main).padForSystemBars()
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.create).setOnClickListener { createClub() }
        findViewById<View>(R.id.join).setOnClickListener { joinClub() }
        render()
    }

    private fun render() {
        val clubs = db.clubsOf(user.email)
        findViewById<View>(R.id.empty).isVisible = clubs.isEmpty()
        val list = findViewById<LinearLayout>(R.id.list)
        list.removeAllViews()
        clubs.forEach { club ->
            list.addView(layoutInflater.inflate(R.layout.item_club, list, false).apply {
                findViewById<TextView>(R.id.name).text = club.name
                findViewById<TextView>(R.id.members).text = "멤버 ${club.members.size}명 · " +
                    club.members.joinToString { if (it.email == user.email) "${it.name}(나)" else it.name }
                findViewById<TextView>(R.id.code).text = club.code
                findViewById<View>(R.id.copy).setOnClickListener { copyCode(club.code) }
                findViewById<View>(R.id.leave).setOnClickListener { confirmLeave(club) }
            })
        }
    }

    private fun createClub() {
        inputDialog("독서모임 만들기", "모임 이름", "만들기", maxLength = 20) { name, layout ->
            if (name.isEmpty()) {
                layout.error = "모임 이름을 입력해 주세요"
                return@inputDialog false
            }
            val club = db.createClub(name, user.email)
            render()
            MaterialAlertDialogBuilder(this)
                .setTitle("모임을 만들었어요")
                .setMessage("초대 코드  ${club.code}\n\n함께 읽을 사람에게 이 코드를 알려 주세요. 코드를 입력하면 '${club.name}'에 들어와요.")
                .setPositiveButton("코드 복사") { _, _ -> copyCode(club.code) }
                .setNegativeButton("닫기", null)
                .show()
            true
        }
    }

    private fun joinClub() {
        inputDialog("초대 코드로 참여", "초대 코드 6자리", "참여", maxLength = 6, isCode = true) { code, layout ->
            val club = db.clubByCode(code)
            when {
                club == null -> layout.error = "이 코드의 모임이 없어요. 코드를 다시 확인해 주세요."
                club.members.any { it.email == user.email } -> layout.error = "이미 참여한 모임이에요"
                else -> {
                    db.addMember(club.id, user.email)
                    render()
                    Toast.makeText(this, "'${club.name}' 모임에 참여했어요", Toast.LENGTH_SHORT).show()
                    return@inputDialog true
                }
            }
            false
        }
    }

    private fun confirmLeave(club: Club) {
        MaterialAlertDialogBuilder(this)
            .setTitle("'${club.name}'에서 나갈까요?")
            .setMessage(if (club.members.size == 1) "마지막 멤버라서 나가면 모임이 사라져요." else "다시 들어오려면 초대 코드가 필요해요.")
            .setNegativeButton("취소", null)
            .setPositiveButton("나가기") { _, _ ->
                db.leaveClub(club.id, user.email)
                // 이 모임 사람들의 감상만 보던 중이었다면 '내 감상만'으로 되돌린다
                if (session.scope == Scope.Club(club.id)) session.scope = Scope.Mine
                render()
            }
            .show()
    }

    private fun copyCode(code: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("초대 코드", code))
        // 안드로이드 13부터는 시스템이 복사 알림을 직접 띄운다
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "초대 코드를 복사했어요", Toast.LENGTH_SHORT).show()
    }

    /** 한 줄 입력 창. onOk가 true를 돌려줄 때만 닫힌다 (틀리면 입력란에 오류 표시) */
    private fun inputDialog(
        title: String,
        hint: String,
        ok: String,
        maxLength: Int,
        isCode: Boolean = false,
        onOk: (String, TextInputLayout) -> Boolean,
    ) {
        val v = layoutInflater.inflate(R.layout.dialog_input, null)
        val layout = v.findViewById<TextInputLayout>(R.id.inputLayout)
        val input = v.findViewById<TextInputEditText>(R.id.input)
        layout.hint = hint
        if (isCode) {
            // 초대 코드는 대문자로만, 자동 완성 없이
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            input.filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(maxLength))
        } else {
            input.filters = arrayOf(InputFilter.LengthFilter(maxLength))
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(v)
            .setNegativeButton("취소", null)
            .setPositiveButton(ok, null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            layout.error = null
            if (onOk(input.text.toString().trim(), layout)) dialog.dismiss()
        }
    }
}
