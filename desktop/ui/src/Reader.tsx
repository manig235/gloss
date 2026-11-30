import {useCallback, useEffect, useMemo, useRef, useState, type MouseEvent as ReactMouseEvent} from 'react';
import {IconButton, Loading, SectionMessage, Button} from '@montage-ui/core';
import {IconArrowLeft} from '@montage-ui/icon';
import {call, errorText, useBackendEvent, type AppState, type ParagraphView, type PopupView, type ReaderView} from './api';
import {WordPanel} from './WordPanel';

/**
 * 읽기 화면(안드로이드 reader/ReaderScreen과 같은 동작, 상태는 백엔드의 ReaderSession).
 * - 단어 누르기 → 팝업(문맥 뜻·단어장에 추가/빼기·문장 해설)
 * - 눌러서 끌기 → 숙어 선택
 * - 단어가 아닌 곳(문장 끝 공백·구두점) → 그 문장 해설, 문장 끝 점(모르는 단어 없는 문장) → 문장 해설
 * - 단어장 단어는 옅은 밑줄
 */
export function Reader({articleId, state, onBack, onLogin}: {articleId: number; state: AppState; onBack: () => void; onLogin: () => void}) {
  const [readerId, setReaderId] = useState<string | null>(null);
  const [view, setView] = useState<ReaderView | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [popup, setPopup] = useState<PopupView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const idRef = useRef<string | null>(null);

  useEffect(() => {
    let closed = false;
    void call<{id: string}>('reader.open', {articleId}).then(({id}) => {
      if (closed) { void call('reader.close', {readerId: id}); return; }
      idRef.current = id; setReaderId(id);
    }).catch(e => setError(errorText(e)));
    return () => { closed = true; if (idRef.current) void call('reader.close', {readerId: idRef.current}).catch(() => {}); idRef.current = null; };
  }, [articleId]);

  useBackendEvent('reader.ui', d => { if (d.id === idRef.current) { setNotFound(d.notFound); if (d.ui) setView(d.ui); } }, []);
  useBackendEvent('reader.popup', d => { if (d.id === idRef.current) setPopup(d.popup); }, []);

  const send = useCallback((action: string, params: Record<string, unknown> = {}) => {
    if (!idRef.current) return;
    void call(action, {readerId: idRef.current, ...params}).catch(e => setError(errorText(e)));
  }, []);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') send('reader.closePopup'); };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [send]);

  // 보이는 문단을 백엔드에 알린다(기사: 분석 앞당기기, 책: 보이는 문단만 분석·읽은 위치).
  const scroller = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const root = scroller.current;
    if (!root || !view) return;
    const visible = new Set<number>();
    let settle: number | undefined;
    const report = () => {
      if (!visible.size) return;
      const list = [...visible].sort((a, b) => a - b);
      send('reader.visible', {first: list[0], last: list[list.length - 1]});
      window.clearTimeout(settle);
      settle = window.setTimeout(() => send('reader.settled', {first: list[0], last: list[list.length - 1]}), 400);
    };
    const io = new IntersectionObserver(entries => {
      for (const e of entries) {
        const i = Number((e.target as HTMLElement).dataset.paragraph);
        if (e.isIntersecting) visible.add(i); else visible.delete(i);
      }
      report();
    }, {root});
    root.querySelectorAll('[data-paragraph]').forEach(el => io.observe(el));
    return () => { io.disconnect(); window.clearTimeout(settle); };
  }, [view?.paragraphs.length, readerId, send]);

  const highlight = popup ? {paragraph: popup.paragraph, start: popup.highlight[0], end: popup.highlight[1], sentence: popup.kind === 'sentence'} : null;

  return <div className={`reader ${popup ? 'with-panel' : ''}`}>
    <div className="reader-bar">
      <IconButton aria-label="뒤로" onClick={onBack}><IconArrowLeft width={22} height={22}/></IconButton>
      <span className="reader-source">{view?.head.sourceName ?? ''}</span>
      {state.analyzer === 'offline' && <span className="offline-chip" title="ChatGPT에 로그인하면 실제 AI 분석으로 바뀌어요">미리보기 분석</span>}
    </div>
    <div className="reader-body">
      <div className="reader-scroll" ref={scroller} onClick={e => { if (e.target === e.currentTarget) send('reader.closePopup'); }}>
        <article className="reader-article">
          {error && <SectionMessage variant="negative" sx={{marginBottom: '16px'}}>{error}</SectionMessage>}
          {notFound && <p className="muted">기사를 찾을 수 없어요.</p>}
          {!view && !notFound && !error && <div className="reader-loading"><Loading size={24}/></div>}
          {view && <>
            <h1 className="reader-title">{view.head.title}</h1>
            {view.head.meta && <p className="reader-meta">{view.head.meta}</p>}
            {view.paragraphs.map(p => <Paragraph key={p.index} p={p}
              highlight={highlight?.paragraph === p.index ? highlight : null}
              onWord={(start, end, phrase) => send('reader.word', {paragraph: p.index, start, end, phrase})}
              onGap={offset => send('reader.sentence', {paragraph: p.index, offset})}
              onMarker={(start, end) => send('reader.marker', {paragraph: p.index, start, end})}/>)}
            {view.article && <p className="reader-source-link"><button className="link" onClick={() => void window.gloss?.control('openExternal', view.article!.url)}>원문 보기</button></p>}
          </>}
        </article>
      </div>
      {popup && <WordPanel popup={popup} send={send} onLogin={onLogin}/>}
    </div>
  </div>;
}

type Segment = {start: number; end: number; token: number | null; deck: boolean; lit: boolean; drag: boolean};

/**
 * 문단 하나. 토큰·밑줄·강조 경계로 글자를 잘라 그린다. 끌기 선택은 이 문단 안에서만(안드로이드와 같음).
 * 문장 끝 점(marker)은 그 문장 끝 글자 뒤에 작은 점으로.
 */
function Paragraph({p, highlight, onWord, onGap, onMarker}: {
  p: ParagraphView;
  highlight: {start: number; end: number; sentence: boolean} | null;
  onWord: (start: number, end: number, phrase: boolean) => void;
  onGap: (offset: number) => void;
  onMarker: (start: number, end: number) => void;
}) {
  const tokens = useMemo(() => pairs(p.tokens), [p.tokens]);
  const deck = useMemo(() => pairs(p.deck), [p.deck]);
  const markers = useMemo(() => pairs(p.markers), [p.markers]);
  const [drag, setDrag] = useState<{from: number; to: number} | null>(null);
  const dragRef = useRef<{from: number; to: number; moved: boolean} | null>(null);

  const dragSpan = drag ? [tokens[Math.min(drag.from, drag.to)][0], tokens[Math.max(drag.from, drag.to)][1]] : null;
  const segments = useMemo(() => {
    const cuts = new Set<number>([0, p.text.length]);
    tokens.forEach(([s, e]) => { cuts.add(s); cuts.add(e); });
    if (highlight) { cuts.add(highlight.start); cuts.add(highlight.end); }
    markers.forEach(([, e]) => cuts.add(e));
    const sorted = [...cuts].filter(c => c >= 0 && c <= p.text.length).sort((a, b) => a - b);
    const out: Segment[] = [];
    let ti = 0;
    for (let i = 0; i + 1 < sorted.length; i++) {
      const s = sorted[i], e = sorted[i + 1];
      while (ti < tokens.length && tokens[ti][1] <= s) ti++;
      const token = ti < tokens.length && tokens[ti][0] <= s && e <= tokens[ti][1] ? ti : null;
      out.push({start: s, end: e, token, deck: deck.some(([ds, de]) => ds < e && s < de),
        lit: !!highlight && highlight.start < e && s < highlight.end,
        drag: !!dragSpan && dragSpan[0] < e && s < dragSpan[1]});
    }
    return out;
  }, [p.text, tokens, deck, markers, highlight?.start, highlight?.end, dragSpan?.[0], dragSpan?.[1]]);

  useEffect(() => {
    if (!drag) return;
    const up = () => {
      const d = dragRef.current;
      dragRef.current = null;
      setDrag(null);
      if (!d) return;
      const a = Math.min(d.from, d.to), b = Math.max(d.from, d.to);
      if (a === b) onWord(tokens[a][0], tokens[a][1], false);
      else onWord(tokens[a][0], tokens[b][1], true);
    };
    window.addEventListener('mouseup', up);
    return () => window.removeEventListener('mouseup', up);
  }, [drag !== null, tokens, onWord]);

  const tokenOf = (e: ReactMouseEvent) => {
    const t = (e.target as HTMLElement).closest('[data-token]') as HTMLElement | null;
    return t ? Number(t.dataset.token) : null;
  };

  if (p.heading) return <h3 className="reader-heading" data-paragraph={p.index}>{p.text}</h3>;
  const markerEnds = new Map(markers.map(([s, e]) => [e, s]));
  return <p className="reader-paragraph" data-paragraph={p.index}
    onMouseDown={e => {
      if (e.button !== 0) return;
      const t = tokenOf(e);
      if (t === null) return;
      e.preventDefault();
      dragRef.current = {from: t, to: t, moved: false};
      setDrag({from: t, to: t});
    }}
    onMouseMove={e => {
      const d = dragRef.current;
      if (!d) return;
      const t = tokenOf(e);
      if (t !== null && t !== d.to) { d.to = t; d.moved = true; setDrag({from: d.from, to: t}); }
    }}
    onClick={e => {
      if (tokenOf(e) !== null || (e.target as HTMLElement).closest('.marker')) return;
      const off = (e.target as HTMLElement).closest('[data-start]') as HTMLElement | null;
      if (off) onGap(Number(off.dataset.start));
    }}>
    {segments.map(s => {
      const cls = [s.token !== null ? 'tok' : 'gap', s.deck ? 'deck' : '', s.lit ? (highlight?.sentence ? 'lit-sentence' : 'lit') : '', s.drag ? 'drag' : ''].filter(Boolean).join(' ');
      const text = p.text.slice(s.start, s.end);
      const markStart = markerEnds.get(s.end);
      return <span key={s.start}>
        <span className={cls} data-token={s.token ?? undefined} data-start={s.start}>{text}</span>
        {markStart !== undefined && <button className="marker" aria-label="문장 해설" onClick={e => { e.stopPropagation(); onMarker(markStart, s.end); }}/>}
      </span>;
    })}
  </p>;
}

function pairs(flat: number[]): [number, number][] {
  const out: [number, number][] = [];
  for (let i = 0; i + 1 < flat.length; i += 2) out.push([flat[i], flat[i + 1]]);
  return out;
}

export function LoginNeeded({onLogin}: {onLogin: () => void}) {
  return <Button size="small" variant="outlined" color="assistive" onClick={onLogin}>ChatGPT 로그인</Button>;
}
