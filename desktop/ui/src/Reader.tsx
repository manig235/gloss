import {Fragment, useCallback, useEffect, useMemo, useRef, useState, type MouseEvent as ReactMouseEvent} from 'react';
import {IconButton, Loading, SectionMessage, Button, TextButton} from '@montage-ui/core';
import {IconArrowLeft} from '@montage-ui/icon';
import {call, errorText, useBackendEvent, type AppState, type BibleNoteView, type ParagraphView, type PopupView, type ReaderView} from './api';
import {WordPanel} from './WordPanel';
import {bibleChapterOf, decorate, labelAt, parseBlock, type Decoration, type NoteMark} from './bookText';
import {BookFooter, BookHeader, BookMenu, ChapterHead, NotePanel} from './BookReader';

/** 책 읽기로 열 때: 장(0부터)·장 안 문단을 주면 그 자리, 없으면 읽던 위치. */
export type BookTarget = {slug: string; chapter?: number; paragraph?: number};

/**
 * 읽기 화면(안드로이드 reader/ReaderScreen과 같은 동작, 상태는 백엔드의 ReaderSession).
 * - 단어 누르기 → 팝업(문맥 뜻·단어장에 추가/빼기·문장 해설)
 * - 눌러서 끌기 → 숙어 선택
 * - 단어가 아닌 곳(문장 끝 공백·구두점) → 그 문장 해설, 문장 끝 점(모르는 단어 없는 문장) → 문장 해설
 * - 단어장 단어는 옅은 밑줄
 * 책([book])이면 같은 화면에 장 머리·장 이동·읽기 모드 메뉴·성경 절 번호/각주를 더한다(BookReader.tsx). 본문은 백엔드가 보이는 곳 둘레만
 * 올려 주고(창), 스크롤이 멈추면 보이는 문단 + 뒤 2개만 분석한다.
 */
export function Reader({articleId, book, state, onBack, onLogin, onToc, onOpenBook}: {
  articleId?: number;
  book?: BookTarget;
  state: AppState;
  onBack: () => void;
  onLogin: () => void;
  /** 책: 메뉴의 "목차"(소설 = 책 상세, 성경 = 장 격자). */
  onToc?: (slug: string, bible: string | null) => void;
  /** 책: 각주 안 다른 구절 열기. */
  onOpenBook?: (target: BookTarget) => void;
}) {
  const [readerId, setReaderId] = useState<string | null>(null);
  const [view, setView] = useState<ReaderView | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [popup, setPopup] = useState<PopupView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [note, setNote] = useState<{note: BibleNoteView; cite: string} | null>(null);
  /** 어려운 단어 자동 추가 첫 안내(설치 후 한 번). */
  const [tip, setTip] = useState(false);
  const [firstVisible, setFirstVisible] = useState<number | null>(null);
  const idRef = useRef<string | null>(null);
  const openKey = book ? `${book.slug}|${book.chapter ?? ''}|${book.paragraph ?? ''}` : `a${articleId}`;

  useEffect(() => {
    let closed = false;
    const params: Record<string, unknown> = book ? {slug: book.slug} : {articleId};
    if (book?.chapter !== undefined) params.chapter = book.chapter;
    if (book?.paragraph !== undefined) params.paragraph = book.paragraph;
    void call<{id: string}>(book ? 'books.open' : 'reader.open', params).then(({id}) => {
      if (closed) { void call('reader.close', {readerId: id}); return; }
      idRef.current = id; setReaderId(id);
    }).catch(e => setError(errorText(e)));
    return () => { closed = true; if (idRef.current) void call('reader.close', {readerId: idRef.current}).catch(() => {}); idRef.current = null; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [openKey]);

  // 받은 화면 상태 수(스크롤 요청은 그 뒤에 온 화면에만 적용한다 — 요청이 새 창보다 먼저 온다).
  const uiCount = useRef(0);
  useBackendEvent('reader.ui', d => { if (d.id === idRef.current) { setNotFound(d.notFound); if (d.ui) { uiCount.current++; setView(d.ui); } } }, []);
  useBackendEvent('reader.popup', d => { if (d.id === idRef.current) { setPopup(d.popup); if (d.popup) setNote(null); } }, []);
  // 읽은 문단의 어려운 단어가 단어장에 들어가면 본문에 밑줄로 보인다. 처음 한 번만 무슨 일인지 알려 준다.
  useBackendEvent('reader.autoAdded', d => { if (d.id === idRef.current && d.firstTime) setTip(true); }, []);
  useEffect(() => {
    if (!tip) return;
    const t = window.setTimeout(() => setTip(false), 10000);
    return () => window.clearTimeout(t);
  }, [tip]);
  // 책: "이 문단을 맨 위로"(모드 전환·장 이동·처음 열기). 문단이 목록에 들어오면 옮긴다.
  const pendingScroll = useRef<{ord: number; seq: number; after: number; at: number; applied?: string} | null>(null);
  const [scrollTick, setScrollTick] = useState(0);
  useBackendEvent('reader.scroll', d => {
    if (d.id !== idRef.current) return;
    pendingScroll.current = {ord: d.ord, seq: d.seq, after: uiCount.current, at: Date.now()};
    setScrollTick(t => t + 1);
    // 화면이 바뀌지 않는 요청(같은 창)이면 새 상태가 안 오니 잠시 뒤 지금 화면에 적용.
    window.setTimeout(() => setScrollTick(t => t + 1), 400);
  }, []);

  const send = useCallback((action: string, params: Record<string, unknown> = {}) => {
    if (!idRef.current) return;
    void call(action, {readerId: idRef.current, ...params}).catch(e => setError(errorText(e)));
  }, []);

  useEffect(() => {
    // 위에 뜬 창(뜻 창·받은 글 확인 창·메뉴)이 Esc로 닫혔으면 그 창만: Montage(Radix) 창은 document에서 먼저 받아 닫고 preventDefault한다.
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape' && !e.defaultPrevented) { send('reader.closePopup'); setNote(null); } };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [send]);

  const bookUi = view?.book ?? null;
  const scroller = useRef<HTMLDivElement>(null);

  // 문단 창(첫 문단-끝 문단-개수). 창이 바뀌면 보이는 문단 관찰과 스크롤 요청을 다시 맞춘다.
  const paraKey = view ? `${view.paragraphs[0]?.index}-${view.paragraphs[view.paragraphs.length - 1]?.index}-${view.paragraphs.length}` : '';
  // 요청을 적용한 뒤 잠깐은 남겨 둔다: 요청과 새 창 사이에 옛 창의 화면 상태(분석 결과 등)가 끼어들면 옛 창에 먼저
  // 적용되는데, 그 뒤 새 창(한번에 읽기: 앞 장이 위에 붙음)이 오면 다시 맞춰야 보던 자리에 머문다. 사용자가 직접 움직이면 그만둔다.
  const dropScroll = useCallback(() => { if (pendingScroll.current?.applied !== undefined) pendingScroll.current = null; }, []);
  useEffect(() => {
    const req = pendingScroll.current;
    const root = scroller.current;
    if (!req || !root || !view) return;
    if (req.applied !== undefined) {
      if (Date.now() - req.at > 1500) { pendingScroll.current = null; return; }
      if (req.applied === paraKey) return;
    } else if (uiCount.current <= req.after && Date.now() - req.at < 350) return;
    const el = root.querySelector(`[data-paragraph="${req.ord}"]`) as HTMLElement | null;
    if (!el) return;
    req.applied = paraKey;
    // 창 맨 앞 문단이면 책 머리까지, 장 첫 문단이면 장 머리까지 보이게.
    const first = view.paragraphs[0]?.index === req.ord && bookUi?.atStart;
    const head = root.querySelector(`[data-head-for="${req.ord}"]`) as HTMLElement | null;
    if (first) root.scrollTop = 0;
    else root.scrollTop += (head ?? el).getBoundingClientRect().top - root.getBoundingClientRect().top - 8;
  }, [scrollTick, view, paraKey, bookUi?.atStart]);

  // 보이는 문단을 백엔드에 알린다(기사: 분석 앞당기기, 책: 창 옮기기·보이는 문단만 분석·읽은 위치·읽음).
  useEffect(() => {
    const root = scroller.current;
    if (!root || !view) return;
    const visible = new Set<number>();
    let settle: number | undefined;
    const report = () => {
      if (!visible.size) return;
      const list = [...visible].sort((a, b) => a - b);
      setFirstVisible(list[0]);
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
  }, [paraKey, readerId, send]);

  // 성경 각주: 화면에 올라온 장마다 한 번 읽어 둔다(설정 "성경 각주 표시"가 꺼지면 비운다).
  const [notes, setNotes] = useState<Map<number, {cite: string; byBlock: Map<number, BibleNoteView[]>}>>(new Map());
  const bibleCode = bookUi?.bible ?? null;
  const showNotes = state.settings.showBibleNotes !== false;
  const chaptersShown = useMemo(() => bibleCode ? [...new Set(view?.paragraphs.map(p => bibleChapterOf(p.index)))] : [], [bibleCode, paraKey]);
  useEffect(() => { setNotes(new Map()); }, [bibleCode, showNotes]);
  useEffect(() => {
    if (!bibleCode || !showNotes) return;
    for (const ch of chaptersShown) {
      if (notes.has(ch)) continue;
      void call<{cite: string; notes: BibleNoteView[]}>('bible.notes', {code: bibleCode, chapter: ch}).then(r => setNotes(m => {
        if (m.has(ch)) return m;
        const byBlock = new Map<number, BibleNoteView[]>();
        for (const n of r.notes) byBlock.set(n.block, [...(byBlock.get(n.block) ?? []), n]);
        return new Map(m).set(ch, {cite: r.cite, byBlock});
      })).catch(() => {});
    }
  }, [bibleCode, showNotes, chaptersShown, notes]);

  const openNote = useCallback((ord: number, n: BibleNoteView) => {
    send('reader.closePopup');
    setNote({note: n, cite: notes.get(bibleChapterOf(ord))?.cite ?? ''});
  }, [notes, send]);

  const highlight = popup ? {paragraph: popup.paragraph, start: popup.highlight[0], end: popup.highlight[1], sentence: popup.kind === 'sentence'} : null;
  const heads = useMemo(() => new Map(bookUi?.heads.map(h => [h.ord, h]) ?? []), [bookUi?.heads]);
  const barLabel = bookUi ? (firstVisible !== null ? labelAt(bookUi.labels, firstVisible) : null) ?? bookUi.chapterLabel ?? bookUi.title : view?.head.sourceName ?? '';

  return <div className={`reader ${popup || note ? 'with-panel' : ''}`}>
    <div className="reader-bar">
      <IconButton aria-label="뒤로" onClick={onBack}><IconArrowLeft width={22} height={22}/></IconButton>
      <span className="reader-source">{barLabel}</span>
      {state.analyzer === 'offline' && <span className="offline-chip" title="ChatGPT에 로그인하면 실제 AI 분석으로 바뀌어요">미리보기 분석</span>}
      {bookUi && <BookMenu mode={bookUi.mode} onMode={m => send('books.mode', {mode: m})} onToc={() => onToc?.(bookUi.slug, bookUi.bible)}/>}
    </div>
    <div className="reader-body">
      <div className="reader-scroll" ref={scroller} onWheel={dropScroll} onTouchStart={dropScroll} onPointerDown={dropScroll} onKeyDown={dropScroll} onClick={e => { if (e.target === e.currentTarget) { send('reader.closePopup'); setNote(null); } }}>
        <article className={`reader-article ${bookUi ? 'book' : ''}`}>
          {error && <SectionMessage variant="negative" sx={{marginBottom: '16px'}}>{error}</SectionMessage>}
          {notFound && <p className="muted">{book ? '책을 찾을 수 없어요.' : '기사를 찾을 수 없어요.'}</p>}
          {!view && !notFound && !error && <div className="reader-loading"><Loading size={24}/></div>}
          {view && <>
            {bookUi ? bookUi.atStart && <BookHeader ui={bookUi}/> : <>
              <h1 className="reader-title">{view.head.title}</h1>
              {view.head.meta && <p className="reader-meta">{view.head.meta}</p>}
            </>}
            {view.paragraphs.map(p => {
              const head = heads.get(p.index);
              const chapterNotes = bibleCode ? notes.get(bibleChapterOf(p.index)) : undefined;
              return <Fragment key={p.index}>
                {head && <ChapterHead head={head} ord={p.index}/>}
                <Paragraph p={p}
                  highlight={highlight?.paragraph === p.index ? highlight : null}
                  bible={!!bibleCode}
                  notes={chapterNotes?.byBlock}
                  onNote={n => openNote(p.index, n)}
                  onWord={(start, end, phrase) => send('reader.word', {paragraph: p.index, start, end, phrase})}
                  onGap={offset => send('reader.sentence', {paragraph: p.index, offset})}
                  onMarker={(start, end) => send('reader.marker', {paragraph: p.index, start, end})}/>
              </Fragment>;
            })}
            {bookUi && <BookFooter ui={bookUi} empty={!view.paragraphs.length} onChapter={i => send('books.chapter', {index: i})}/>}
            {view.article?.url && <p className="reader-source-link"><button className="link" onClick={() => void window.gloss?.control('openExternal', view.article!.url)}>원문 보기</button></p>}
          </>}
        </article>
      </div>
      {tip && <p className="notice reader-tip" role="status">읽은 문단의 어려운 단어는 단어장에 저절로 들어가요(밑줄). 아는 단어는 눌러서 빼면 돼요.
        <TextButton size="small" color="assistive" onClick={() => setTip(false)}>닫기</TextButton></p>}
      {popup && <WordPanel popup={popup} send={send} onLogin={onLogin}/>}
      {!popup && note && <NotePanel note={note.note} cite={note.cite} onClose={() => setNote(null)}
        onRef={ref => void call<{slug: string; chapter: number; paragraph: number | null}>('bible.locate', ref.verse === null ? {code: ref.code, chapter: ref.chapter} : {code: ref.code, chapter: ref.chapter, verse: ref.verse})
          .then(t => onOpenBook?.({slug: t.slug, chapter: t.chapter, ...(t.paragraph !== null ? {paragraph: t.paragraph} : {})}))
          .catch(e => setError(errorText(e)))}/>}
    </div>
  </div>;
}

type Segment = {start: number; end: number; token: number | null; deck: boolean; lit: boolean; drag: boolean};

/**
 * 문단 하나. 토큰·밑줄·강조 경계로 글자를 잘라 그린다. 끌기 선택은 이 문단 안에서만(안드로이드와 같음).
 * 문장 끝 점(marker)은 그 문장 끝 글자 뒤에 작은 점으로.
 * 성경([bible])이면 문단 extra로 절 번호(위첨자)·각주 표시(a, b…)·시 줄 들여쓰기를 글자 사이에 끼워 그린다(글자 위치는 그대로).
 */
function Paragraph({p, highlight, bible, notes, onNote, onWord, onGap, onMarker}: {
  p: ParagraphView;
  highlight: {start: number; end: number; sentence: boolean} | null;
  bible?: boolean;
  notes?: Map<number, BibleNoteView[]>;
  onNote?: (n: BibleNoteView) => void;
  onWord: (start: number, end: number, phrase: boolean) => void;
  onGap: (offset: number) => void;
  onMarker: (start: number, end: number) => void;
}) {
  const tokens = useMemo(() => pairs(p.tokens), [p.tokens]);
  const deck = useMemo(() => pairs(p.deck), [p.deck]);
  const markers = useMemo(() => pairs(p.markers), [p.markers]);
  const [drag, setDrag] = useState<{from: number; to: number} | null>(null);
  const dragRef = useRef<{from: number; to: number; moved: boolean} | null>(null);
  const block = useMemo(() => bible ? parseBlock(p.extra) : null, [bible, p.extra]);
  const blockNotes = block ? notes?.get(block.block) : undefined;
  const decor: Decoration | null = useMemo(() => block && block.kind !== 'h'
    ? decorate(p.text, block, (blockNotes ?? []).map((n, i): NoteMark => ({offset: n.offset, label: n.label, id: i})))
    : null, [block, p.text, blockNotes]);

  const dragSpan = drag ? [tokens[Math.min(drag.from, drag.to)][0], tokens[Math.max(drag.from, drag.to)][1]] : null;
  const segments = useMemo(() => {
    const cuts = new Set<number>([0, p.text.length]);
    tokens.forEach(([s, e]) => { cuts.add(s); cuts.add(e); });
    if (highlight) { cuts.add(highlight.start); cuts.add(highlight.end); }
    markers.forEach(([, e]) => cuts.add(e));
    decor?.cuts.forEach(c => cuts.add(c));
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
  }, [p.text, tokens, deck, markers, decor, highlight?.start, highlight?.end, dragSpan?.[0], dragSpan?.[1]]);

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

  if (p.heading) {
    const level = block?.kind === 'h' ? block.level : null;
    return <h3 className={`reader-heading${level !== null ? ` lvl-${level}` : ''}`} data-paragraph={p.index}>{p.text}</h3>;
  }
  const markerEnds = new Map(markers.map(([s, e]) => [e, s]));
  const renderSegment = (s: Segment) => {
    const cls = [s.token !== null ? 'tok' : 'gap', s.deck ? 'deck' : '', s.lit ? (highlight?.sentence ? 'lit-sentence' : 'lit') : '', s.drag ? 'drag' : ''].filter(Boolean).join(' ');
    const text = p.text.slice(s.start, s.end);
    const markStart = markerEnds.get(s.end);
    const verse = decor?.verses.get(s.start);
    const noteMarks = decor?.notes.get(s.end);
    return <span key={s.start}>
      {verse !== undefined && <sup className="verse-num" aria-label={`${verse}절`}>{verse}</sup>}
      <span className={cls} data-token={s.token ?? undefined} data-start={s.start}>{text}</span>
      {markStart !== undefined && <button className="marker" aria-label="문장 해설" onClick={e => { e.stopPropagation(); onMarker(markStart, s.end); }}/>}
      {noteMarks?.map(m => <button key={m.id} className="note-mark" aria-label={`각주 ${m.label}`}
        onMouseDown={e => e.stopPropagation()}
        onClick={e => { e.stopPropagation(); const n = blockNotes?.[m.id]; if (n) onNote?.(n); }}>{m.label}</button>)}
    </span>;
  };
  // 시·목록: 줄마다 블록(들여쓰기), 줄바꿈 글자는 그리지 않는다.
  const body = decor?.lines
    ? decor.lines.map(l => <span key={l.start} className={`poem-line indent-${l.indent}`}>
        {segments.filter(s => s.start >= l.start && s.end <= l.end && s.end > s.start).map(renderSegment)}
      </span>)
    : segments.map(renderSegment);
  const kindClass = decor ? ` bible kind-${decor.kind}` : '';
  return <p className={`reader-paragraph${kindClass}`} data-paragraph={p.index}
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
      if (tokenOf(e) !== null || (e.target as HTMLElement).closest('.marker, .note-mark')) return;
      const off = (e.target as HTMLElement).closest('[data-start]') as HTMLElement | null;
      if (off) onGap(Number(off.dataset.start));
    }}>
    {body}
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
