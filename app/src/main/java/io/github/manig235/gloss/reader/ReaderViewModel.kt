package io.github.manig235.gloss.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.app
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.dict.Dictionary
import io.github.manig235.gloss.dict.warmUp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 읽기 화면의 안드로이드 ViewModel. 상태와 동작은 플랫폼 독립 [ReaderSession]에 있고(PC도 같은 것을 쓴다),
 * 여기서는 viewModelScope(메인)로 세션을 만들고 화면이 부르는 함수를 그대로 넘긴다.
 */
class ReaderViewModel(content: ReaderContent) : ViewModel() {

    constructor(articleId: Long) : this(ArticleContent(articleId))

    val session = ReaderSession(content, viewModelScope)

    init {
        viewModelScope.launch(Dispatchers.IO) { Dictionary.warmUp(Graph.app) }
    }

    val content: ReaderContent get() = session.content
    val ui get() = session.ui
    val notFound get() = session.notFound
    val popup get() = session.popup
    val explain get() = session.explain
    val events get() = session.events

    fun refresh() = session.refresh()
    fun sentenceFor(paragraphIndex: Int, span: Span) = session.sentenceFor(paragraphIndex, span)
    fun sentenceView(paragraphIndex: Int, span: Span) = session.sentenceView(paragraphIndex, span)
    fun paragraphText(index: Int) = session.paragraphText(index)
    fun onVisible(firstOrd: Int, lastOrd: Int) = session.onVisible(firstOrd, lastOrd)
    fun onSettled(firstOrd: Int, lastOrd: Int, after: Int = 2) = session.onSettled(firstOrd, lastOrd, after)
    fun retryParagraph(index: Int) = session.retryParagraph(index)
    fun openWord(paragraphIndex: Int, selection: Span, isPhrase: Boolean) = session.openWord(paragraphIndex, selection, isPhrase)
    fun openSentence(paragraphIndex: Int, offset: Int) = session.openSentence(paragraphIndex, offset)
    fun openSentenceSpan(paragraphIndex: Int, span: Span) = session.openSentenceSpan(paragraphIndex, span)
    fun retryPopup() = session.retryPopup()
    fun retryExplanation() = session.retryExplanation()
    fun closePopup() = session.closePopup()
    fun addToVocab() = session.addToVocab()
    fun removeFromVocab() = session.removeFromVocab()
    fun undoRemove(card: Card) = session.undoRemove(card)
}
