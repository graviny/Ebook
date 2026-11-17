package com.example.ebook

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.util.Patterns
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputLayout

/** 로그인과 회원가입을 한 화면에서 전환한다 */
class LoginActivity : AppCompatActivity() {
    private val db by lazy { AppDb.get(this) }
    private val session by lazy { Session(this) }
    private var signUpMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 시연용 계정·모임·감상 (디버그 빌드에서만, 처음 한 번)
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) seedDemo(db)
        if (session.user != null) return openLibrary()  // 이미 로그인돼 있으면 바로 서재로
        enableEdgeToEdge()
        setContentView(R.layout.activity_login)
        findViewById<View>(R.id.main).padForSystemBars()
        signUpMode = savedInstanceState?.getBoolean("signUpMode") ?: false

        val nameLayout = findViewById<TextInputLayout>(R.id.nameLayout)
        val emailLayout = findViewById<TextInputLayout>(R.id.emailLayout)
        val passwordLayout = findViewById<TextInputLayout>(R.id.passwordLayout)
        val submit = findViewById<MaterialButton>(R.id.submit)
        val switchMode = findViewById<MaterialButton>(R.id.switchMode)

        fun render() {
            nameLayout.isVisible = signUpMode
            submit.text = if (signUpMode) "가입하고 시작하기" else "로그인"
            switchMode.text = if (signUpMode) "이미 계정이 있나요? 로그인" else "처음이신가요? 회원가입"
            listOf(nameLayout, emailLayout, passwordLayout).forEach { it.error = null }
        }

        switchMode.setOnClickListener {
            signUpMode = !signUpMode
            render()
        }

        submit.setOnClickListener {
            val name = nameLayout.editText!!.text.toString().trim()
            val email = emailLayout.editText!!.text.toString().trim().lowercase()
            val password = passwordLayout.editText!!.text.toString()

            nameLayout.error = if (signUpMode && name.isEmpty()) "닉네임을 입력해 주세요" else null
            emailLayout.error = if (Patterns.EMAIL_ADDRESS.matcher(email).matches()) null else "이메일 형식을 확인해 주세요"
            passwordLayout.error = if (password.length >= 6) null else "비밀번호는 6자 이상이에요"
            if (listOf(nameLayout, emailLayout, passwordLayout).any { it.error != null }) return@setOnClickListener

            val user = if (signUpMode) db.signUp(email, name, password) else db.login(email, password)
            when {
                user != null -> {
                    session.login(user)
                    openLibrary()
                }
                signUpMode -> emailLayout.error = "이미 가입된 이메일이에요"
                else -> passwordLayout.error = "이메일 또는 비밀번호가 맞지 않아요"
            }
        }

        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("signUpMode", signUpMode)
    }

    private fun openLibrary() {
        startActivity(Intent(this, LibraryActivity::class.java))
        finish()
    }
}
