package com.samsung.health.mysteps

import com.samsung.health.mysteps.domain.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ChatCommandsTest {
    private val commands = ChatCommands(File("../../mobile-ui/chat-commands.tsv").readText())
    private fun run(text: String, tasks: List<String> = emptyList(), prior: String? = null, lastTask: String? = null) =
        deviceReply(requireNotNull(commands.parse(text)) { text }, tasks, prior, lastTask)

    @Test fun aTaskCanBeAddedOnceRetrievedAndCompletedByName() {
        val added = run("할 일에 발표 자료 정리 추가해줘!").tasks
        assertEquals(listOf("발표 자료 정리"), added)
        assertEquals(added, run("발표 자료 정리를 할 일에 추가해줘", added).tasks)
        assertTrue(run("내 할 일 보여줘", added).text.contains("발표 자료 정리"))
        assertTrue(run("웰코야, 그거 완료했어", added, lastTask = added.single()).tasks.isEmpty())
        assertEquals(added, run("그거 완료했어", added, lastTask = null).tasks)
        val both = run("할 일에 영어 공부 추가해줘", added)
        val completed = run("웰코야, 그거 끝냈어", both.tasks, lastTask = both.taskReference)
        assertEquals(added, completed.tasks)
        assertEquals(added, run("그거 다 했어", completed.tasks, lastTask = completed.taskReference).tasks)
        assertEquals(added, run("웰코야, 할 일에 발표 자료 정리 좀 추가해줘").tasks)
        assertEquals("웰코야, 잘했어!", run("공유할 문구: 웰코야, 잘했어!").shareText)
        assertTrue(run("할 일 완료: 발표 자료 정리", added).tasks.isEmpty())
    }
    @Test fun ambiguousOrNegatedRequestsPreserveTheList() {
        val items = listOf("발표 준비", "메일 확인")
        assertEquals(items, run("그거 완료했어", items).tasks)
        assertEquals(items, run("할 일에 이메일 확인 추가하지 마", items).tasks)
        assertEquals(items, run("할 일 완료: 발표", items).tasks)
        assertNull(commands.parse("할 일을 어떻게 하면 잘 관리할 수 있어?"))
        assertNull(commands.parse("그거 아직 못 끝냈어"))
        assertNull(commands.parse("그거 다 했어야 했는데"))
        assertEquals(items, run("할 일에 그거 추가해줘", items).tasks)
    }
    @Test fun urgentRequestsOfferAnExplicitDialerWithoutOpeningIt() {
        assertTrue(run("지금 숨을 못 쉬겠어, 근처 병원 찾아줘").emergency)
        assertTrue(run("구급차 불러줘").emergency)
        assertNull(commands.parse("119에 전화하지 마"))
        assertNull(commands.parse("어제 숨을 못 쉬었는데 지금은 괜찮아"))
    }
    @Test fun sharingIsAPreviewAndNeverSendsToSomeone() {
        assertEquals("회의는 4시!", run("공유할 문구: 회의는 4시!").shareText)
        assertEquals("오후 4시", run("방금 답변 공유해줘", prior = "오후 4시").shareText)
        assertNull(run("그 답변 공유해줘").shareText)
        assertEquals("external", commands.parse("유진에게 카톡 보내줘")?.action)
        assertNull(commands.parse("택시 예약해줘야 할까?"))
    }
}
