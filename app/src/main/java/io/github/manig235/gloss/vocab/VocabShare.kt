package io.github.manig235.gloss.vocab

import android.content.Context
import android.content.Intent
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.review.ReviewRepo
import java.util.Calendar

/**
 * 공유 창(카카오톡 등)으로 보낼 단어 목록 문구. 오늘 저장한 단어가 있으면 오늘 것, 없으면 최근 [RECENT]개.
 * 기사별로 묶어 제목·링크를 붙인다. DB를 읽으므로 IO 스레드에서 부르는 게 좋다(작아서 UI에서도 괜찮다).
 */
fun shareText(context: Context): String = VocabShare.text(Graph.vocab.all(), System.currentTimeMillis())

/** 공유 창을 띄운다. 단어가 없으면 false. */
fun shareVocab(context: Context, text: String = shareText(context)): Boolean {
    if (text.isBlank()) return false
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooser = Intent.createChooser(send, "단어 공유").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
    return true
}

object VocabShare {
    const val RECENT = 10

    /** [cards]는 최근 저장 순(Graph.vocab.all()). 단어가 없으면 빈 문자열. */
    fun text(cards: List<Card>, now: Long, startOfToday: Long = ReviewRepo.startOfDay(now)): String {
        if (cards.isEmpty()) return ""
        val sorted = cards.sortedByDescending { it.createdAt }
        val today = sorted.filter { it.createdAt >= startOfToday }
        val picked = today.ifEmpty { sorted.take(RECENT) }
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val head = if (today.isNotEmpty()) "[Gloss] ${cal.get(Calendar.MONTH) + 1}월 ${cal.get(Calendar.DAY_OF_MONTH)}일에 모은 단어 ${picked.size}개"
        else "[Gloss] 최근 모은 단어 ${picked.size}개"

        val sb = StringBuilder(head).append('\n')
        // 기사별로 묶는다(저장 순서 유지). 기사 없는 카드는 맨 끝.
        val groups = picked.groupBy { it.articleUrl ?: it.articleTitle ?: "" }
        for ((key, group) in groups.entries.sortedBy { if (it.key.isEmpty()) 1 else 0 }) {
            sb.append('\n')
            val first = group.first()
            if (key.isNotEmpty()) {
                first.articleTitle?.takeIf { it.isNotBlank() }?.let { sb.append("■ ").append(it).append('\n') }
            }
            for (c in group) {
                sb.append("· ").append(c.info.lemma)
                c.info.pos?.takeIf { it.isNotBlank() }?.let { sb.append(" (").append(it).append(')') }
                sb.append(" — ").append(c.info.meaningKo).append('\n')
            }
            first.articleUrl?.takeIf { it.isNotBlank() }?.let { sb.append(it).append('\n') }
        }
        return sb.toString().trimEnd()
    }
}
