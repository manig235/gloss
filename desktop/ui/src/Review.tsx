import {useEffect, useRef, useState, type KeyboardEvent} from 'react';
import {Button, TextButton, Loading, ProgressIndicator, ContentBadge} from '@montage-ui/core';
import {call, errorText, type ReviewQuestion, type ReviewState} from './api';
import * as WordSlots from './wordSlots';

/**
 * 복습(안드로이드 review/ReviewScreen과 같은 규칙): 기사 문장 빈칸 + 문맥 뜻 + 글자 수, 직접 입력.
 * 단어마다 입력칸 하나(띄어쓰기는 치지 않음, 맞힌 칸은 다음 칸으로, 빈 칸에서 지우기는 앞 칸으로).
 * 채점·FSRS는 백엔드(AnswerCheck·Fsrs), 칸 동작은 wordSlots.ts(WordSlots.kt와 같은 규칙).
 */
export function Review({onExit}: {onExit: () => void}) {
  const [state, setState] = useState<ReviewState | null>(null);
  const [error, setError] = useState<string | null>(null);
  /** "알아요"로 방금 뺀 단어(몇 초 동안 되돌리기). */
  const [known, setKnown] = useState<string | null>(null);
  const run = (action: string, params: Record<string, unknown> = {}) =>
    call<ReviewState>(action, params).then(s => { setState(s); setError(null); return s; }).catch(e => { setError(errorText(e)); return null; });
  useEffect(() => { void run('review.start'); }, []);
  useEffect(() => {
    if (!known) return;
    const t = window.setTimeout(() => setKnown(null), 6000);
    return () => window.clearTimeout(t);
  }, [known]);
  const markKnown = () => void run('review.known').then(s => setKnown(s?.knownLemma ?? null));
  const undoKnown = () => { setKnown(null); void call('review.undoKnown').catch(e => setError(errorText(e))); };

  if (error && !state) return <div className="page"><p className="error-text">{error}</p></div>;
  if (!state) return <div className="page center"><Loading size={28}/></div>;
  return <div className="page review">
    {(state.phase === 'asking' || state.phase === 'feedback') && <div className="review-progress">
      <ProgressIndicator percent={state.total ? (state.done / state.total) * 100 : 0} sx={{flex: 1}}/>
      <span>{state.done} / {state.total}</span>
    </div>}
    {error && <p className="error-text">{error}</p>}
    {known && <p className="notice known-notice" role="status">‘{known}’ — 아는 단어로 뺐어요. 다시 자동으로 넣지 않아요.
      <TextButton size="small" color="primary" onClick={undoKnown}>되돌리기</TextButton></p>}
    {state.phase === 'empty' && <Empty s={state} onExit={onExit}/>}
    {state.phase === 'asking' && state.card && <Question key={`${state.card.id}-${state.done}-${state.total}`} q={state.card} hintUsed={state.hintUsed}
      onHint={() => void run('review.hint')} onSubmit={(typed, giveUp) => void run('review.submit', {typed, giveUp})} onKnown={markKnown}/>}
    {state.phase === 'feedback' && state.card && state.result && <Feedback s={state} onNext={() => void run('review.next')}/>}
    {state.phase === 'summary' && state.summary && <Summary s={state} onAgain={() => void run('review.start')} onExit={onExit}/>}
  </div>;
}

function Empty({s, onExit}: {s: ReviewState; onExit: () => void}) {
  const e = s.empty!;
  return <div className="review-empty">
    <h2>{e.hasCards ? '지금 복습할 단어가 없어요' : '아직 단어장이 비어 있어요'}</h2>
    <p className="muted">{e.hasCards
      ? `${e.newWaiting > 0 ? '오늘 볼 새 단어는 다 봤어요. ' : ''}${e.nextDueText ? `다음 복습은 ${e.nextDueText}${e.nextDueCount ? ` · ${e.nextDueCount}개` : ''}` : ''}`
      : '글을 읽으면 어려운 단어가 단어장에 모이고, 여기서 그 문장으로 복습해요.'}</p>
    <Button size="medium" variant="outlined" color="assistive" onClick={onExit}>홈으로</Button>
  </div>;
}

function letters(q: ReviewQuestion) {
  const n = q.lengths.reduce((a, b) => a + b, 0);
  return q.targets.length > 1 ? `${q.targets.length}단어 · ${n}글자` : `${n}글자`;
}

/** 문장 속 빈칸: 정답 글자 수만큼 칸, 입력한 글자가 앞부터 채워진다. 힌트를 쓰면 첫 칸에 첫 글자. */
function Blank({q, slots, hint}: {q: ReviewQuestion; slots: string[]; hint: boolean}) {
  return <span className="blank" aria-label={`빈칸 ${letters(q)}`}>
    {q.targets.map((t, w) => <span key={w} className="blank-word">
      {Array.from({length: t.length}, (_, k) => {
        const typed = slots[w]?.[k];
        const shown = typed ?? (hint && w === 0 && k === 0 ? q.first : '');
        return <span key={k} className={`blank-cell ${typed ? 'filled' : ''}`}>{shown}</span>;
      })}
    </span>)}
  </span>;
}

function Question({q, hintUsed, onHint, onSubmit, onKnown}: {q: ReviewQuestion; hintUsed: boolean; onHint: () => void; onSubmit: (typed: string, giveUp: boolean) => void; onKnown: () => void}) {
  const [slots, setSlots] = useState<string[]>(() => q.targets.map(() => ''));
  const [focus, setFocus] = useState(0);
  const inputs = useRef<(HTMLInputElement | null)[]>([]);
  useEffect(() => { inputs.current[focus]?.focus(); }, [focus]);
  const input = WordSlots.join(slots);

  function change(i: number, value: string) {
    const e = WordSlots.edit(slots, i, value.replace(/\n/g, ' '), q.targets);
    setSlots(e.slots);
    setFocus(e.focus);
    if (e.focus !== i) inputs.current[e.focus]?.focus();
  }
  function key(i: number, e: KeyboardEvent<HTMLInputElement>) {
    if (e.nativeEvent.isComposing) return;
    if (e.key === 'Enter') { e.preventDefault(); if (input.trim()) onSubmit(input, false); }
    else if (e.key === 'Backspace' && slots[i] === '') {
      const to = WordSlots.backspaceTarget(slots, i);
      if (to !== i) { e.preventDefault(); setFocus(to); inputs.current[to]?.focus(); }
    }
  }
  function hint() {
    onHint();
    if (!input.trim()) { const next = [...slots]; next[0] = q.first; setSlots(next); setFocus(0); inputs.current[0]?.focus(); }
  }

  return <div className="question">
    <p className="question-sentence">{q.before}<Blank q={q} slots={slots} hint={hintUsed}/>{q.after}</p>
    <div className="question-meaning">
      <div className="question-tags">{q.pos && <ContentBadge size="xsmall" variant="outlined">{q.pos}</ContentBadge>}{q.form && <span className="muted">{q.form}</span>}<span className="muted">{letters(q)}</span></div>
      <p className="meaning">{q.meaning}</p>
    </div>
    <div className="slots">
      {q.targets.map((t, i) => <input key={i} ref={el => { inputs.current[i] = el; }} className="slot" aria-label={`${i + 1}번째 단어`}
        style={{width: `calc(${Math.max(t.length + 1, (slots[i]?.length ?? 0) + 1)}ch + 28px)`}}
        value={slots[i]} autoComplete="off" autoCorrect="off" autoCapitalize="off" spellCheck={false}
        onFocus={() => setFocus(i)} onChange={e => change(i, e.target.value)} onKeyDown={e => key(i, e)}/>)}
    </div>
    <div className="question-actions">
      <div className="button-row">
        <TextButton color="assistive" onClick={onKnown}>알아요</TextButton>
        <TextButton color="assistive" onClick={() => onSubmit('', true)}>모르겠어요</TextButton>
      </div>
      <div className="button-row">
        <Button size="medium" variant="outlined" color="assistive" disabled={hintUsed} onClick={hint}>{hintUsed ? '힌트 사용' : '힌트'}</Button>
        <Button size="medium" disabled={!input.trim()} onClick={() => onSubmit(input, false)}>확인</Button>
      </div>
    </div>
    {q.source && <p className="question-source">{q.source}</p>}
  </div>;
}

const VERDICT: Record<string, string> = {CORRECT: '정답!', TYPO: '거의 맞았어요(오타)', WRONG: '아쉬워요'};

function Feedback({s, onNext}: {s: ReviewState; onNext: () => void}) {
  const r = s.result!, q = s.card!;
  const ref = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    const onKey = (e: globalThis.KeyboardEvent) => { if (e.key === 'Enter') { e.preventDefault(); onNext(); } };
    // 확인을 누른 그 Enter가 바로 다음으로 넘기지 않게 한 박자 뒤에 붙인다.
    const t = window.setTimeout(() => window.addEventListener('keydown', onKey), 150);
    return () => { window.clearTimeout(t); window.removeEventListener('keydown', onKey); };
  }, [onNext]);
  const title = r.correct && s.hintUsed ? '힌트 보고 정답!' : r.rating === 'EASY' ? '빠르게 정답!' : VERDICT[r.outcome];
  return <div className="question">
    <div className={`verdict ${r.correct ? 'good' : 'bad'}`}><strong>{title}</strong>{!r.correct && r.typed && <span>입력: {r.typed}</span>}</div>
    <p className="question-sentence">{q.before}<mark className="answer">{r.answer}</mark>{q.after}</p>
    <p className="meaning">{q.meaning}</p>
    <p className="muted">다음 복습 {r.nextDueText}</p>
    <div className="question-actions end"><Button ref={ref} size="medium" onClick={onNext}>다음</Button></div>
  </div>;
}

function Summary({s, onAgain, onExit}: {s: ReviewState; onAgain: () => void; onExit: () => void}) {
  const sum = s.summary!;
  return <div className="review-summary">
    <h2>오늘 복습 끝!</h2>
    <p className="muted">{sum.reviewed}개 중 {sum.firstTryCorrect}개를 한 번에 맞혔어요.{sum.nextDueText ? ` 다음 복습은 ${sum.nextDueText}.` : ''}</p>
    {sum.known > 0 && <p className="muted small">아는 단어 {sum.known}개는 단어장에서 뺐어요. 다시 자동으로 넣지 않아요.</p>}
    <ul className="summary-list">{sum.attempts.map((a, i) => <li key={i}><strong>{a.answer}</strong><span>{a.meaning}</span><span className={`tag ${a.outcome === 'WRONG' ? 'bad' : 'good'}`}>{a.outcome === 'WRONG' ? '다시' : a.rating === 'EASY' ? '쉬움' : a.outcome === 'TYPO' ? '오타' : '정답'}</span></li>)}</ul>
    <div className="button-row"><Button size="medium" variant="outlined" color="assistive" onClick={onExit}>홈으로</Button><Button size="medium" onClick={onAgain}>남은 복습 확인</Button></div>
  </div>;
}
