package me.rgunny.kachi.notification.worker.adapter.outbound.sender.discord

/**
 * 알림 본문이 글자 그대로 보이게 바꾼 Discord의 `content`.
 */
internal class DiscordContent private constructor(
    val text: String,
    /** 자르기 전 길이. */
    val fullLength: Int,
) {

    val isCut: Boolean
        get() = fullLength > MAX_LENGTH

    companion object {

        const val MAX_LENGTH = 2000

        /** 잘린 본문의 끝에 붙이는 말줄임표(링크 바로 뒤에서 잘려도 링크에 들지 않게 하는 공백을 앞에 둠). */
        private const val ELLIPSIS = " …"

        /** 링크를 끝내는 문자(Java의 `\s`에 없는 전각 공백과 NBSP를 더함). */
        private const val LINK_END = """\s\p{Z}\uFEFF<"""

        /** Discord가 링크로 바꾸는 범위(이 안의 문자는 서식이 되지 않고, `\`를 붙이면 링크의 주소가 바뀜). */
        private const val LINK = """https?://[^$LINK_END]+[^$LINK_END.,:;"')\]]"""

        /** 줄 머리에서만 제목, 인용, 목록이 되는 문자. */
        private const val LINE_START_MARK = """^\h*(?:[#>+-]|\d+\.)"""

        /** 어디에서나 강조, 코드, 스포일러, 링크, 이모지가 되는 문자. */
        private const val INLINE_MARK = """[\\*_~`|\[@]|:(?=[^\s:]+:)"""

        /** 꺾쇠 안에서 멘션, 명령, 이모지, 시각이 되는 문자(링크 바로 뒤의 `<`에 `\`를 붙이면 링크에 들어 꺾쇠의 다음 문자를 바꿈). */
        private const val ANGLE_MARK = """<(?=https?://)|(?<=<)[#/]|(?<=<[^\s:>]{0,32}):"""

        private val PIECE = Regex(
            "$LINK|(?<mark>$LINE_START_MARK|$INLINE_MARK|$ANGLE_MARK)|.",
            setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL),
        )

        /**
         * 서식 문자를 이스케이프하고 Discord의 상한에 맞춰 자르는 함수.
         */
        fun of(message: String): DiscordContent {
            val pieces = PIECE.findAll(message).map(::escape).toList()
            val fullLength = pieces.sumOf { it.length }
            val text = if (fullLength > MAX_LENGTH) cut(pieces) else pieces.joinToString("")

            return DiscordContent(text = text, fullLength = fullLength)
        }

        private fun cut(pieces: List<String>): String {
            return buildString {
                for (piece in pieces) {
                    if (length + piece.length + ELLIPSIS.length > MAX_LENGTH) break
                    append(piece)
                }
                append(ELLIPSIS)
            }
        }

        private fun escape(piece: MatchResult): String {
            val value = piece.value

            return if (piece.groups["mark"] == null) value else value.dropLast(1) + "\\" + value.last()
        }
    }
}
