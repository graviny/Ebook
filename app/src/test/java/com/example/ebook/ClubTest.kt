package com.example.ebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ClubTest {
    @Test
    fun scopeSurvivesSaving() {
        listOf(Scope.Mine, Scope.Everyone, Scope.Club(42)).forEach {
            assertEquals(it, Scope.decode(it.encode()))
        }
        // 저장된 값이 없거나 망가졌으면 스포일러 걱정 없는 '내 감상만'
        assertEquals(Scope.Mine, Scope.decode(null))
        assertEquals(Scope.Mine, Scope.decode("club:abc"))
    }

    @Test
    fun inviteCodeIsSixUnambiguousChars() {
        val random = Random(1)
        repeat(1000) {
            val code = newInviteCode(random)
            assertTrue(code, code.matches(Regex("[A-HJ-NP-Z2-9]{6}")))  // 0, O, 1, I 없음
        }
    }
}
