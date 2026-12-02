import {useEffect, useMemo, useState} from 'react';
import {Button, ContentBadge, IconButton, Loading, SearchField, Modal, ModalContainer, ModalHeading} from '@montage-ui/core';
import {IconTrash} from '@montage-ui/icon';
import {call, control, errorText, type AppState, type CardView} from './api';
import type {Route} from './App';

/**
 * 뜻 창에서 넣은 카드처럼 기사·글·책 없이 보낸 단어만 있는 카드(문장 = 정답 = 보낸 단어·짧은 구, 출처 없음).
 * 문장 줄이 단어를 한 번 더 보여 줄 뿐이라 대신 보낸 형태(원형과 다를 때)와 "보낸 단어"를 보인다.
 */
const wordOnly = (c: CardView) => !c.source && !c.book && !c.url && c.sentence.trim() === c.answer.trim();

/**
 * 단어장: 목록 + CSV 내보내기(엑셀용, UTF-8 BOM) + 단어장 파일 내보내기/가져오기(기기 사이 옮기기, 자동 동기화 없음).
 * 파일 대화상자와 읽기·쓰기는 셸(Electron main)이 하고, 내용은 백엔드가 만든다/합친다.
 */
export function Vocab({state, go}: {state: AppState; go?: (r: Route) => void}) {
  const [cards, setCards] = useState<CardView[] | null>(null);
  const [query, setQuery] = useState('');
  const [notice, setNotice] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [doomed, setDoomed] = useState<CardView | null>(null);

  const reload = () => void call<CardView[]>('vocab.list').then(setCards).catch(e => setNotice(errorText(e)));
  useEffect(reload, [state.counts.vocab, state.counts.due]);

  const shown = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!cards || !q) return cards ?? [];
    return cards.filter(c => c.lemma.toLowerCase().includes(q) || c.answer.toLowerCase().includes(q) || c.meaningKo.includes(q));
  }, [cards, query]);

  async function run(action: string, done: (r: any) => string | null) {
    setBusy(true); setNotice(null);
    try { const r = await control(action); const text = r == null ? null : done(r); if (text) setNotice(text); reload(); }
    catch (e) { setNotice(errorText(e)); }
    finally { setBusy(false); }
  }

  // 책 카드 "책에서 보기": 지운 소설이면 상세(다시 받기), 그 밖은 그 자리(안드로이드 VocabScreen과 같음).
  async function openBook(c: CardView) {
    const b = c.book;
    if (!b || !go) return;
    try {
      const {target} = await call<{target: 'read' | 'detail'}>('books.source', {slug: b.slug, chapter: b.chapter});
      go(target === 'detail' ? {name: 'book', slug: b.slug} : {name: 'bookRead', slug: b.slug, chapter: b.chapter, paragraph: b.paragraph});
    } catch (e) { setNotice(errorText(e)); }
  }

  return <div className="page vocab">
    <header className="page-header">
      <h1>단어장 <span className="count">{cards?.length ?? ''}</span></h1>
      <div className="button-row">
        <Button size="small" variant="outlined" color="assistive" disabled={busy || !cards?.length} onClick={() => void run('exportCsv', name => `${name}로 저장했어요.`)}>CSV 내보내기</Button>
        <Button size="small" variant="outlined" color="assistive" disabled={busy || !cards?.length} onClick={() => void run('exportVocab', name => `${name}로 저장했어요. 다른 PC나 기기에서 가져오기로 옮길 수 있어요.`)}>단어장 파일 내보내기</Button>
        <Button size="small" variant="outlined" color="assistive" disabled={busy} onClick={() => void run('importVocab', r => `새 단어 ${r.added}개를 넣고 ${r.updated}개를 더 최근 복습 기록으로 바꿨어요.${r.skipped ? ` ${r.skipped}개는 그대로 두었어요.` : ''}`)}>가져오기</Button>
      </div>
    </header>
    {notice && <p className="notice" role="status">{notice}</p>}
    {cards && cards.length > 0 && <SearchField width="100%" placeholder="단어나 뜻으로 찾기" value={query} onChange={e => setQuery(e.target.value)} sx={{marginBottom: '12px'}}/>}
    {!cards ? <div className="row-loading"><Loading size={20}/></div>
      : cards.length === 0 ? <div className="placeholder-card"><p>아직 단어가 없어요. 글을 읽으면 어려운 단어가 여기에 저절로 모여요. 모르는 단어를 눌러 직접 넣을 수도 있어요.</p></div>
      : <ul className="vocab-list">
        {shown.map(c => <li key={c.id} className="vocab-row">
          <div className="vocab-main">
            <div className="vocab-word">
              <strong>{c.lemma}</strong>
              {c.pos && <ContentBadge size="xsmall" variant="outlined">{c.pos}</ContentBadge>}
              {c.ipa && <span className="ipa">{c.ipa}</span>}
            </div>
            <p className="vocab-meaning">{c.meaningKo}</p>
            {wordOnly(c)
              ? c.answer.toLowerCase() !== c.lemma.toLowerCase() && <p className="vocab-form">보낸 형태: {c.answer}{c.form ? ` · ${c.form}` : ''}</p>
              : <p className="vocab-sentence">{c.sentence.slice(0, c.answerStart)}<mark>{c.sentence.slice(c.answerStart, c.answerEnd)}</mark>{c.sentence.slice(c.answerEnd)}</p>}
            <p className="vocab-meta">{c.source ? <span>{c.source}</span> : wordOnly(c) && <span>보낸 단어</span>}<span className={c.isDue && c.state !== 'NEW' ? 'due' : ''}>{c.state === 'NEW' ? '새 단어' : c.isDue ? '지금 복습' : `다음 복습 ${c.dueText}`}</span>{c.book && go && <button className="link small-link" onClick={() => void openBook(c)}>책에서 보기</button>}</p>
          </div>
          <IconButton aria-label={`${c.lemma} 단어장에서 빼기`} onClick={() => setDoomed(c)}><IconTrash width={18} height={18}/></IconButton>
        </li>)}
      </ul>}
    <Modal open={doomed !== null} onOpenChange={v => { if (!v) setDoomed(null); }}>
      <ModalContainer size="medium" sx={{padding: '24px', borderRadius: '20px'}}>
        <ModalHeading sx={{margin: 0, fontSize: '18px', fontWeight: 700}}>“{doomed?.lemma}”를 단어장에서 뺄까요?</ModalHeading>
        <p className="muted" style={{margin: '10px 0 20px'}}>복습 기록도 함께 지워지고, 이 단어는 다시 자동으로 넣지 않아요.</p>
        <div className="button-row end">
          <Button size="small" variant="outlined" color="assistive" onClick={() => setDoomed(null)}>취소</Button>
          <Button size="small" color="negative" onClick={() => { const c = doomed; setDoomed(null); if (c) void call('vocab.delete', {cardId: c.id}).then(reload); }}>빼기</Button>
        </div>
      </ModalContainer>
    </Modal>
  </div>;
}
