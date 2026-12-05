package com.samsung.health.mysteps.presentation

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

/** Shown by the system permission screen without starting a data read or a network request. */
class HealthPermissionRationale : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "웰시코기 건강 기록 사용 안내"
        val content = TextView(this).apply {
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            textSize = 17f
            text = """Health Connect에서 삼성 헬스가 공유한 활동·수면·심박·신체 측정·섭취 기록 중 허용한 항목을 읽어, 내 건강 가이드 화면에 출처와 시각을 표시해요.

                워치 수신과 서버 전송은 따로 켤 수 있어요. 기록을 첨부해 질문하거나 '코치가 먼저 제안하기'에 동의하면 목표와 허용 기록이 코치 서버와 안내된 AI 모델로 전송돼요. 일반 채팅의 답변과 대화는 Firebase에 저장돼요.

                Health Connect의 백그라운드 읽기는 별도 권한이에요. 내 건강 가이드에서 가이드를 끄면 폰에 보관하던 워치 측정값과 목표, 최근 제안이 삭제돼요. 설정에서 데이터 전송을 중단하거나 계정 삭제를 요청할 수 있고, Health Connect에서는 항목별 권한을 회수할 수 있어요.""".trimIndent()
        }
        setContentView(ScrollView(this).apply { addView(content) })
    }
}
