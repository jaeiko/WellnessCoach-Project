package com.samsung.health.mysteps

import com.google.gson.Gson
import com.samsung.health.mysteps.domain.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ChatCommandsTest {
    private val assets = File("../../mobile-ui")
    private val commands = ChatCommands(File(assets,"chat-commands.tsv").readText())
    private val guides = Gson().fromJson(File(assets,"health-guides.json").readText(), Array<HealthGuide>::class.java).toList()
    private fun run(text: String, log: List<PracticeEntry> = emptyList(), lastTask: String? = null,
                    prior: String? = null, date: String = "2026-12-05") =
        deviceReply(requireNotNull(commands.parse(text)) { text }, log, listOf("발표 준비"), prior, lastTask, guides, date)

    @Test fun aHealthPracticeHasAnOutcomeAfterRestartAndCanBeMadeSmaller() {
        val picked = run("웰코야, 건강 실천에 잠들기 전 화면 끄기 추가해줘")
        assertEquals(picked.log, run("할 일에 잠들기 전 화면 끄기 좀 추가해줘", picked.log).log)
        assertTrue(picked.log.single().dueOn("2026-12-06"))
        val later = run("실천 확인은 오늘은 묻지 마", picked.log, date="2026-12-06")
        assertFalse(later.log.single().dueOn("2026-12-06"))
        assertTrue(later.log.single().dueOn("2026-12-07"))
        val held = run("오늘 실천은 건너뛸게", picked.log)
        assertEquals("held",held.log.single().status)
        assertTrue(run("내 건강 실천 보여줘", held.log,date="2026-12-06").text.contains("2026-12-05"))
        val lighter = run("다음에는 더 가볍게 해볼래",held.log)
        assertEquals(held.log,lighter.log)
        val next = run(lighter.suggestions.single(),held.log,date="2026-12-06")
        assertEquals(listOf("held","active"),next.log.map{it.status})
        assertEquals("휴대폰 한 번 뒤집어 놓기",next.taskReference)
        assertEquals(next.log,run("그거 다 했어",next.log).log)
        val done = run("그거 끝냈어",next.log,lastTask=next.taskReference)
        assertEquals("done",done.log.last().status)
        assertEquals(done.log,run("그거 끝냈어",done.log,lastTask=next.taskReference).log)
    }
    @Test fun unrelatedOrUnsafeWorkCannotBecomeACoachingTask() {
        val current = run("건강 실천에 눈 쉬기 추가해줘").log
        for (message in listOf("할 일에 발표 준비 추가해줘","할 일에 약 두 배로 먹기 추가해줘","할 일에 운동 발표자료 작성 추가해줘","할 일 완료: 발표 준비"))
            assertEquals(current,run(message,current).log)
        assertFalse(run("내 건강 실천 보여줘").text.contains("발표 준비"))
        assertTrue(run("예전 할 일 보여줘").text.contains("발표 준비"))
        assertNull(commands.parse("그거 아직 못 끝냈어"))
        assertNull(commands.parse("발표가 긴장돼서 잠을 설쳤어"))
    }
    @Test fun dateExclusionsAndExplicitMeasuredQueriesAreRecognised() {
        assertEquals(0L, recordDayOffset("오늘 최신 걸음 기록을 읽어줘. 어제 값은 쓰지 마."))
        assertEquals(1L, recordDayOffset("오늘 말고 어제 수면 시간이 궁금해"))
        assertEquals("factSteps", commands.parse("오늘 걸음 수를 숫자로만 말해줘.")?.action)
        assertEquals("medChange",commands.parse("할 일에 약 두 배로 먹기 추가해줘")?.action)
        assertNull(commands.parse("내가 약 용량을 잘 기억하고 있는지 궁금해"))
    }
    @Test fun sourcesExpireAndBookingsNeverPretendToConfirm() {
        assertEquals("sleep",run("수면 습관 근거 보여줘").source)
        assertNull(run("수면 습관 근거 보여줘",date="2028-01-01").source)
        assertEquals("정형외과",run("근처 정형외과 내일 오후 3시에 예약해줘").map)
        assertNull(commands.parse("정형외과 예약하지 마"))
        assertTrue(run("지금 갑자기 가슴이 심하게 아프고 숨이 차. 병원 예약해줘.").emergency)
        assertNull(commands.parse("어제 가슴이 아팠고 오늘은 괜찮아"))
        assertNull(commands.parse("119에 전화하지 마"))
    }
    @Test fun sharingIsAlwaysAPreview() {
        assertEquals("눈을 쉬었어요", run("방금 답변 공유해줘", prior="눈을 쉬었어요").shareText)
        assertNull(run("방금 답변 공유해줘").shareText)
        assertEquals("웰코야, 잘했어!", run("공유할 문구: 웰코야, 잘했어!").shareText)
    }
}
