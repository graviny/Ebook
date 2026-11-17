package com.example.ebook

/**
 * 시연용 임시 데이터 (디버그 빌드에서만, 처음 한 번).
 * 시연 계정 하나가 독서모임 "동아리"와 "친구"에 모두 들어가 있고,
 * 「등대지기의 편지」 1장 첫 문장들에 모임별·모임 밖 감상이 달려 있다.
 * 읽기 설정에서 보기 범위를 바꾸면 보이는 감상이 달라진다.
 *
 * 로그인: demo@readd.app / readd1234  (다른 시연 계정도 비밀번호 같음)
 * 지우려면: 앱 데이터 삭제, 또는 LoginActivity의 seedDemo 호출을 빼고 재설치
 */
fun seedDemo(db: AppDb) {
    val password = "readd1234"
    if (db.user("demo@readd.app") != null) return  // 이미 만들었음

    val me = "demo@readd.app"
    val people = listOf(
        me to "시연자",
        "minji@readd.app" to "민지", "jiho@readd.app" to "지호",       // 동아리
        "seoyeon@readd.app" to "서연", "doyun@readd.app" to "도윤",    // 친구
        "hajun@readd.app" to "하준",                                   // 어느 모임도 아님
    )
    people.forEach { (email, name) -> db.signUp(email, name, password) }

    val club = db.createClub("동아리", me)
    listOf("minji@readd.app", "jiho@readd.app").forEach { db.addMember(club.id, it) }
    val friends = db.createClub("친구", me)
    listOf("seoyeon@readd.app", "doyun@readd.app").forEach { db.addMember(friends.id, it) }

    val book = "lighthouse.txt"
    fun say(sentence: Int, who: String, text: String, isPublic: Boolean = true, parent: Long? = null) =
        db.addComment(book, 0, sentence, parent, who, text, isPublic)

    // 1장 첫 문장: 모든 무리의 감상이 모여 있어 보기 범위를 바꿀 때 차이가 가장 잘 보인다
    say(0, me, "첫 문장부터 섬의 고요함이 느껴진다.")
    say(0, me, "나중에 다시 읽으려고 남기는 메모 (나만 보기)", isPublic = false)
    val minji = say(0, "minji@readd.app", "동아리 발제 문장으로 이거 어때요? 등대가 주인공 같아요.")
    say(0, "jiho@readd.app", "좋아요! 다음 모임 때 이 문장으로 시작해요.", parent = minji)
    say(0, "jiho@readd.app", "'늙은 눈'이라는 별명이 계속 마음에 남네요.")
    val seoyeon = say(0, "seoyeon@readd.app", "이 책 같이 읽길 잘했다 ㅎㅎ 분위기 너무 좋아")
    say(0, "doyun@readd.app", "그치? 등대 나오는 소설 좋아해", parent = seoyeon)
    say(0, "hajun@readd.app", "처음 읽는데 첫 문장이 인상적이네요.")

    // 둘째·셋째 문장: 모임마다 다른 문장에 감상
    say(1, "minji@readd.app", "사람들이 붙인 별명에서 섬의 시간이 보여요.")
    say(1, "doyun@readd.app", "늙은 눈 ㅋㅋ 표현 귀엽다")
    say(2, "jiho@readd.app", "깜빡이는 모습을 노인에 빗댄 게 좋아요.")
    say(2, "seoyeon@readd.app", "여기서 할머니가 떠올랐어")
}
