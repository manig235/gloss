package io.github.manig235.gloss

import android.app.Application
import io.github.manig235.gloss.dict.warmUp
import io.github.manig235.gloss.sources.installAndroid

/**
 * 기능별 초기화 훅. 병렬 개발 중 GlossApp 충돌을 줄이려고 따로 둔다.
 * 각 기능은 여기에 한 줄씩 추가한다.
 */
object AppInit {
    fun run(app: Application) {
        io.github.manig235.gloss.sources.SourcesPlatform.installAndroid(app) // RSS 파서·로그·캐시 폴더(sources/)
        Thread({
            io.github.manig235.gloss.dict.Dictionary.warmUp(app) // 폰 안 사전 미리 읽기(dict/)
            // 예전 버전에서 저장된 기능어(the, of …) 카드는 단어장에서 뺀다(숙어는 그대로).
            runCatching { Graph.vocab.deleteWhereLemma { !it.contains(' ') && io.github.manig235.gloss.dict.Stopwords.contains(it) } }
        }, "dict-warmup").start()
        io.github.manig235.gloss.ai.AiInit.run(app) // Codex 런타임·분석기·로그인 상태
        io.github.manig235.gloss.update.UpdateScheduler.apply(app) // 하루 한 번 새 버전 확인(update/)
        io.github.manig235.gloss.review.DailyReminder.schedule(app) // 하루 한 번 알림 예약(review/)
        io.github.manig235.gloss.books.BooksAndroid.init(app) // 받기 준비·성경(BSB) 자산·끊긴 받기는 실패로(books/)
        io.github.manig235.gloss.reader.ShareShortcut.publish(app) // 공유 창 맨 윗줄 "Gloss로 분석"(reader/)
    }
}
