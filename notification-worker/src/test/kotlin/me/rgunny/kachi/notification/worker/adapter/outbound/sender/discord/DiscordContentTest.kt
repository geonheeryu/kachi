package me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

@DisplayName("DiscordContent")
class DiscordContentTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("formattedMessages")
    @DisplayName("서식 문자를 글자 그대로 보이게 이스케이프한다")
    fun keepFormattingCharactersAsText(message: String, expected: String) {
        assertEquals(expected, DiscordContent.of(message).text)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("messagesWithUrl")
    @DisplayName("Discord가 링크로 바꾸는 범위의 글자는 바꾸지 않고 그 밖의 서식 문자만 이스케이프한다")
    fun keepUrlUnchanged(message: String, expected: String) {
        assertEquals(expected, DiscordContent.of(message).text)
    }

    @Test
    @DisplayName("이스케이프한 길이가 상한과 같으면 자르지 않는다")
    fun keepContentAtLimit() {
        val content = DiscordContent.of("*".repeat(LIMIT / 2))

        assertEquals("\\*".repeat(LIMIT / 2), content.text)
        assertFalse(content.isCut)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("messagesOverLimit")
    @DisplayName("상한을 넘으면 이스케이프한 문자, 서로게이트 쌍, URL의 가운데가 아닌 곳에서 자른다")
    fun cutWithinContentLimit(name: String, message: String, expected: String) {
        val content = DiscordContent.of(message)

        assertEquals(expected, content.text)
        assertTrue(content.text.length <= LIMIT)
        assertTrue(content.isCut)
    }

    private companion object {
        const val LIMIT = 2000

        @JvmStatic
        fun formattedMessages(): List<Arguments> {
            return listOf(
                Arguments.of("평범한 본문 3.5% 2026-01-01 10:30", "평범한 본문 3.5% 2026-01-01 10:30"),
                Arguments.of("**굵게** _기울임_ ~~취소~~", """\*\*굵게\*\* \_기울임\_ \~\~취소\~\~"""),
                Arguments.of("`코드` ||가림||", """\`코드\` \|\|가림\|\|"""),
                Arguments.of("""이미 \*이스케이프""", """이미 \\\*이스케이프"""),
                Arguments.of("[속보](제목)", """\[속보](제목)"""),
                Arguments.of("@everyone <@1> <@&2> <#3>", """\@everyone <\@1> <\@&2> <\#3>"""),
                Arguments.of("</cmd:1> <id:home> <t:3> <t:3:R>", """<\/cmd\:1> <id\:home> <t\:3> <t\:3:R>"""),
                Arguments.of("<:kachi:1> <a:kachi:1>", """<\:kachi:1> <a\:kachi:1>"""),
                Arguments.of("A < B, a/b", "A < B, a/b"),
                Arguments.of(":smile: 감성: 긍정", """\:smile: 감성: 긍정"""),
                Arguments.of("# 제목\n-# 작게\n> 인용\n>>> 끝까지", "\\# 제목\n\\-# 작게\n\\> 인용\n\\>>> 끝까지"),
                Arguments.of("- 기사\n  - 하위\n* 별\n12. 번호", "\\- 기사\n  \\- 하위\n\\* 별\n12\\. 번호"),
                Arguments.of("A - B > C # 1. D", "A - B > C # 1. D"),
            )
        }

        @JvmStatic
        fun messagesWithUrl(): List<Arguments> {
            return listOf(
                Arguments.of("https://news.test/a_b_c?x=*1*&t=~2", "https://news.test/a_b_c?x=*1*&t=~2"),
                Arguments.of("- 제목_1\n  http://news.test/a_b\n_끝_", "\\- 제목\\_1\n  http://news.test/a_b\n\\_끝\\_"),
                Arguments.of("**https://news.test/a_b", """\*\*https://news.test/a_b"""),
                Arguments.of("||https://news.test/a_b||", """\|\|https://news.test/a_b||"""),
                Arguments.of("`https://news.test/a_b`", """\`https://news.test/a_b`"""),
                Arguments.of("[제목](https://news.test/a_b)", """\[제목](https://news.test/a_b)"""),
                Arguments.of("[https://news.test/a_b]", """\[https://news.test/a_b]"""),
                Arguments.of("<https://news.test/a_b>**굵게**", """<https://news.test/a_b>\*\*굵게\*\*"""),
                Arguments.of("<https://news.test/a_b", "<https://news.test/a_b"),
                Arguments.of("https://news.test/a_b<https://news.test/c_d>", "https://news.test/a_b<https://news.test/c_d>"),
                Arguments.of("**https://news.test/a_b**", """\*\*https://news.test/a_b**"""),
                Arguments.of("https://news.test/?q=a|b_c", "https://news.test/?q=a|b_c"),
                Arguments.of("https://news.test/a_b<#1>", """https://news.test/a_b<\#1>"""),
                Arguments.of("https://news.test/a_b:<t:3>", """https://news.test/a_b:<t\:3>"""),
                Arguments.of("https://news.test/a_b:\u3000감성:", "https://news.test/a_b:\u3000감성:"),
                Arguments.of("https://news.test/a_b\u3000**굵게**", "https://news.test/a_b\u3000\\*\\*굵게\\*\\*"),
                Arguments.of("https://news.test/a_b\u00A0**굵게**", "https://news.test/a_b\u00A0\\*\\*굵게\\*\\*"),
                Arguments.of("ftp://news.test/a_b", """ftp://news.test/a\_b"""),
            )
        }

        @JvmStatic
        fun messagesOverLimit(): List<Arguments> {
            val url = "https://news.test/a_b"

            return listOf(
                Arguments.of("상한보다 한 글자 긴 본문", "가".repeat(LIMIT + 1), "가".repeat(LIMIT - 2) + " …"),
                Arguments.of("이스케이프해서 길어진 본문", "*".repeat(LIMIT), "\\*".repeat(LIMIT / 2 - 1) + " …"),
                Arguments.of("이스케이프한 문자의 가운데", "가" + "*".repeat(LIMIT), "가" + "\\*".repeat(LIMIT / 2 - 2) + " …"),
                Arguments.of("서로게이트 쌍의 가운데", "가" + "😀".repeat(LIMIT), "가" + "😀".repeat(LIMIT / 2 - 2) + " …"),
                Arguments.of("URL의 가운데", "가".repeat(LIMIT - 10) + url, "가".repeat(LIMIT - 10) + " …"),
                Arguments.of("URL의 바로 뒤", url + " " + "가".repeat(LIMIT), url + " " + "가".repeat(LIMIT - url.length - 3) + " …"),
                Arguments.of("상한보다 긴 URL", "https://news.test/" + "a".repeat(LIMIT), " …"),
            )
        }
    }
}
