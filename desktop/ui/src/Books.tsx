import {useEffect, useMemo, useState} from 'react';
import {Button, ContentBadge, IconButton, Loading, ProgressIndicator, SearchField, SegmentedControl, SegmentedControlItem, Modal, ModalContainer, ModalHeading} from '@montage-ui/core';
import {IconArrowLeft, IconBook, IconChevronRight} from '@montage-ui/icon';
import {call, errorText, useBackendEvent, type BibleBookView, type BibleHomeView, type BookDetailView, type BooksHomeView, type ShelfItem} from './api';
import type {Route} from './App';
import {tocRows} from './bookText';
import './books.css';

/*
 * 책 화면들(안드로이드 books/BooksHome·BookDetailScreen, books/bible/BibleScreens의 PC판). 데이터는 백엔드 DesktopBooks.
 * 받기 진행률은 "books" 알림(책 DB가 바뀜)마다 다시 읽는다.
 */

/** 책 DB가 바뀔 때마다 [load]를 다시 부른다. */
function useBooksData<T>(load: () => Promise<T>, deps: unknown[]): [T | null, string | null] {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [tick, setTick] = useState(0);
  useBackendEvent('books', () => setTick(t => t + 1), []);
  useEffect(() => {
    let live = true;
    load().then(d => { if (live) { setData(d); setError(null); } }).catch(e => { if (live) setError(errorText(e)); });
    return () => { live = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tick, ...deps]);
  return [data, error];
}

const isBusy = (s: ShelfItem['book']) => s?.state === 'DOWNLOADING' || s?.state === 'IMPORTING';

/** 난이도 배지(쉬움 채움·중간 테두리·어려움 회색). */
function LevelBadge({level, label}: {level: number | null; label: string | null}) {
  if (!level || !label) return null;
  return <ContentBadge size="xsmall" variant={level === 2 ? 'outlined' : 'solid'} color={level === 3 ? 'neutral' : 'accent'}>{label}</ContentBadge>;
}

// ── 홈 [책] 탭 ─────────────────────────────────────────

/** 홈 책 탭: 이어 읽기 → 소설 서재(내 책 · 받을 수 있는 책) → 성경. */
export function BooksTab({go}: {go: (r: Route) => void}) {
  const [data, error] = useBooksData(() => call<BooksHomeView>('books.home'), []);
  const [actionError, setActionError] = useState<string | null>(null);
  const download = (slug: string) => void call('books.download', {slug}).catch(e => setActionError(errorText(e)));
  if (error) return <p className="error-text" role="alert">{error}</p>;
  if (!data) return <div className="row-loading"><Loading size={20}/></div>;
  const c = data.continue;
  return <div className="books-tab">
    {actionError && <p className="error-text" role="alert">{actionError}</p>}
    {c && <button className="continue-card" onClick={() => go({name: 'bookRead', slug: c.slug})}>
      <span className="continue-text">
        <span className="continue-label">이어 읽기</span>
        <span className="continue-title">{c.title}</span>
        {c.chapterTitle && <span className="continue-sub">{c.chapterTitle}</span>}
      </span>
      <IconChevronRight width={24} height={24} className="continue-chevron"/>
    </button>}

    <section className="home-section">
      <h2>소설 서재</h2>
      <p className="section-sub">Standard Ebooks의 무료 고전. 누르면 한 권을 받아 이 PC에 넣어요.</p>
      {data.mine.length > 0 && <>
        <h3 className="shelf-sub">내 책</h3>
        <ul className="shelf">{data.mine.map(s => <ShelfRow key={s.slug} s={s} onOpen={() => go({name: 'book', slug: s.slug})}
          onDownload={s.book?.state === 'FAILED' ? () => download(s.slug) : undefined} downloadLabel="다시 받기"/>)}</ul>
        <h3 className="shelf-sub">받을 수 있는 책</h3>
      </>}
      <ul className="shelf">{data.available.map(s => <ShelfRow key={s.slug} s={s} onOpen={() => go({name: 'book', slug: s.slug})} onDownload={() => download(s.slug)}/>)}</ul>
    </section>

    <section className="home-section">
      <h2>성경</h2>
      <button className="bible-entry" onClick={() => go({name: 'bible'})}>
        <IconBook width={24} height={24} className="bible-entry-icon"/>
        <span className="bible-entry-text"><strong>Berean Standard Bible</strong><span>구약·신약 66권 · 장마다 열어 읽기</span></span>
        <IconChevronRight width={20} height={20} className="chevron"/>
      </button>
    </section>
  </div>;
}

function ShelfRow({s, onOpen, onDownload, downloadLabel = '받기'}: {s: ShelfItem; onOpen: () => void; onDownload?: () => void; downloadLabel?: string}) {
  const b = s.book;
  return <li className="shelf-row">
    <button className="shelf-main" onClick={onOpen}>
      <span className="shelf-title">{s.title}</span>
      <span className="shelf-meta">
        <LevelBadge level={s.level} label={s.levelLabel}/>
        <span className={b?.state === 'FAILED' ? 'failed' : ''}>{[s.author, s.status].filter(Boolean).join(' · ')}</span>
      </span>
      {isBusy(b) && <ProgressIndicator percent={Math.round(Math.max(0.02, b!.progress) * 100)} sx={{marginTop: '10px'}}/>}
    </button>
    {onDownload ? <Button size="small" variant="outlined" color="assistive" onClick={onDownload}>{downloadLabel}</Button>
      : <IconChevronRight width={20} height={20} className="chevron"/>}
  </li>;
}

// ── 책 상세·목차 ───────────────────────────────────────

/** 책 상세: 받기 / 읽기(이어 읽기) / 삭제(본문·분석만, 카드는 남음) + 목차(편이 많으면 검색). */
export function BookDetail({slug, go, onBack}: {slug: string; go: (r: Route) => void; onBack: () => void}) {
  const [d, error] = useBooksData(() => call<BookDetailView>('books.detail', {slug}), [slug]);
  const [query, setQuery] = useState('');
  const [expanded, setExpanded] = useState<Set<number>>(new Set());
  const [confirm, setConfirm] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const rows = useMemo(() => d ? tocRows(d.parts, d.chapters, query, expanded) : [], [d, query, expanded]);
  const act = (action: string) => void call(action, {slug}).catch(e => setActionError(errorText(e)));
  const read = (chapter?: number) => go({name: 'bookRead', slug, ...(chapter !== undefined ? {chapter} : {})});

  const b = d?.book ?? null;
  const readable = !!d?.chapters.some(c => c.ready);
  const busy = isBusy(b);
  return <div className="page book-detail">
    <div className="back-row"><IconButton aria-label="뒤로" onClick={onBack}><IconArrowLeft width={22} height={22}/></IconButton></div>
    {error && <p className="error-text" role="alert">{error}</p>}
    {!d ? !error && <div className="row-loading"><Loading size={20}/></div> : <>
      <h1 className="book-title">{d.title}</h1>
      <p className="book-meta">
        <LevelBadge level={d.level} label={d.levelLabel}/>
        <span className={b?.state === 'FAILED' ? 'failed' : ''}>{[d.author, d.status].filter(Boolean).join(' · ')}</span>
      </p>
      {busy && <ProgressIndicator percent={Math.round(Math.max(0.02, b!.progress) * 100)} sx={{marginTop: '14px', maxWidth: '420px'}}/>}
      <div className="book-actions">
        {!b || b.state === 'NONE' || b.state === 'FAILED'
          ? d.inCatalog && <Button size="large" onClick={() => act('books.download')}>{b?.state === 'FAILED' ? '다시 받기' : '받기'}</Button>
          : readable ? <Button size="large" onClick={() => read()}>{b.opened ? '이어 읽기' : '처음부터 읽기'}</Button>
          : <Button size="large" disabled>받는 중…</Button>}
        {b && b.state !== 'NONE' && <Button size="large" variant="outlined" color="assistive" onClick={() => setConfirm(true)}>{busy ? '받기 취소' : '삭제'}</Button>}
      </div>
      {(!b || b.state === 'NONE' || b.state === 'FAILED') && <p className="muted small book-note">Standard Ebooks(CC0)에서 이 책 한 권만 받아요.</p>}
      {actionError && <p className="error-text" role="alert">{actionError}</p>}

      {d.chapters.length > 0 && <section className="toc">
        <h2>{d.parts.length ? `목차 · ${d.parts.length}편` : `목차 · ${d.chapters.length}장`}</h2>
        {d.parts.length >= 8 && <SearchField width="100%" placeholder="편 제목으로 찾기" value={query} onChange={e => setQuery(e.target.value)} sx={{margin: '10px 0 4px'}}/>}
        <ul className="toc-list">{rows.map(r => r.kind === 'part'
          ? <li key={r.key}><button className="toc-row part" disabled={!r.chapters.some(c => c.ready)} onClick={() => {
              if (r.chapters.length === 1) read(r.chapters[0].index);
              else setExpanded(e => { const n = new Set(e); if (n.has(r.partId)) n.delete(r.partId); else n.add(r.partId); return n; });
            }}>
              <span className="toc-title">{r.title}</span>
              <span className="toc-sub">{r.chapters.every(c => c.read) ? '읽음' : r.chapters.length > 1 ? `${r.chapters.length}장` : ''}</span>
              {r.chapters.length === 1 && <IconChevronRight width={18} height={18} className="chevron"/>}
            </button></li>
          : <li key={r.key}><button className={`toc-row ${r.indent ? 'indent' : ''}`} disabled={!r.ready} onClick={() => read(r.index)}>
              <span className="toc-title">{r.title}</span>
              <span className="toc-sub">{!r.ready ? '넣는 중' : r.read ? '읽음' : ''}</span>
              <IconChevronRight width={18} height={18} className="chevron"/>
            </button></li>)}</ul>
      </section>}
    </>}
    <Modal open={confirm && !!b} onOpenChange={v => { if (!v) setConfirm(false); }}>
      <ModalContainer size="medium" sx={{padding: '24px', borderRadius: '20px'}}>
        <ModalHeading sx={{margin: 0, fontSize: '18px', fontWeight: 700}}>‘{d?.title}’을(를) 지울까요?</ModalHeading>
        <p className="muted" style={{margin: '10px 0 20px'}}>책 본문과 분석 결과를 지워요. 단어장에 저장한 단어는 그대로 남아요.</p>
        <div className="button-row end">
          <Button size="small" variant="outlined" color="assistive" onClick={() => setConfirm(false)}>취소</Button>
          <Button size="small" color="negative" onClick={() => { setConfirm(false); act('books.delete'); }}>지우기</Button>
        </div>
      </ModalContainer>
    </Modal>
  </div>;
}

// ── 성경 ──────────────────────────────────────────────

/** 성경 첫 화면: 구약/신약 권 격자. 처음 탭은 마지막에 읽은 권 쪽. */
export function BibleHome({go, onBack}: {go: (r: Route) => void; onBack: () => void}) {
  const [s, error] = useBooksData(() => call<BibleHomeView>('bible.home'), []);
  const [tab, setTab] = useState<'ot' | 'nt' | null>(null);
  const t = tab ?? (s?.last && !s.last.ot ? 'nt' : 'ot');
  const books = s?.books.filter(b => b.ot === (t === 'ot')) ?? [];
  return <div className="page bible-home">
    <div className="back-row"><IconButton aria-label="뒤로" onClick={onBack}><IconArrowLeft width={22} height={22}/></IconButton><span className="back-title">성경</span></div>
    {error && <p className="error-text" role="alert">{error}</p>}
    {!s ? !error && <div className="row-loading"><Loading size={20}/></div> : <>
      <h1 className="book-title">Berean Standard Bible</h1>
      <p className="muted">단어를 누르며 읽는 영어 성경. 장마다 열어 읽어요.</p>
      {s.last && <Button size="medium" sx={{marginTop: '16px'}} onClick={() => go({name: 'bookRead', slug: s.last!.slug})}>이어 읽기 · {s.last.label}</Button>}
      <SegmentedControl size="medium" value={t} onValueChange={v => setTab(v === 'nt' ? 'nt' : 'ot')} sx={{width: '320px', margin: '20px 0 14px'}}>
        <SegmentedControlItem value="ot">구약 39권</SegmentedControlItem>
        <SegmentedControlItem value="nt">신약 27권</SegmentedControlItem>
      </SegmentedControl>
      <div className="bible-grid">{books.map(b => <button key={b.code} className={`bible-cell ${b.pos !== null ? 'started' : ''}`} onClick={() => go({name: 'bibleBook', code: b.code})}>
        <span className="bible-cell-en">{b.en.replace(/^(\d) /, '$1 ')}</span>
        <span className="bible-cell-ko">{b.ko}{b.pos !== null && <strong>{b.pos + 1}{b.chapterWord}</strong>}</span>
      </button>)}</div>
      <p className="bible-attr">{s.attribution}</p>
    </>}
  </div>;
}

/** 권 하나의 장 격자(처음 열면 장 자리를 만든다). 읽은 장·지금 장 표시. */
export function BibleBook({code, go, onBack}: {code: string; go: (r: Route) => void; onBack: () => void}) {
  const [s, error] = useBooksData(() => call<BibleBookView>('bible.book', {code}), [code]);
  return <div className="page bible-book">
    <div className="back-row"><IconButton aria-label="뒤로" onClick={onBack}><IconArrowLeft width={22} height={22}/></IconButton><span className="back-title">{s?.ko ?? '성경'}</span></div>
    {error && <p className="error-text" role="alert">{error}</p>}
    {!s ? !error && <div className="row-loading"><Loading size={20}/></div> : <>
      <h1 className="book-title">{s.en}</h1>
      <p className="muted">{s.ko} · {s.chapterCount}{s.chapterWord}</p>
      <Button size="medium" sx={{marginTop: '16px'}} onClick={() => go({name: 'bookRead', slug: s.slug, ...(s.started ? {} : {chapter: 0})})}>
        {s.started ? `이어 읽기 · ${s.pos + 1}${s.chapterWord}` : `1${s.chapterWord}부터 읽기`}
      </Button>
      <p className="muted small book-note">읽기 화면 메뉴에서 ‘한번에 읽기’를 고르면 한 권을 이어서 읽을 수 있어요.</p>
      <div className="chapter-grid">{s.chapters.map(c => {
        const current = s.started && c.index === s.pos;
        return <button key={c.index} className={`chapter-cell ${current ? 'current' : c.read ? 'read' : ''}`}
          aria-label={`${c.index + 1}${s.chapterWord}${c.read ? ' 읽음' : ''}`} onClick={() => go({name: 'bookRead', slug: s.slug, chapter: c.index})}>{c.index + 1}</button>;
      })}</div>
    </>}
  </div>;
}
