import {useEffect, useRef, useState} from 'react';
import {Button, TextButton, TextField, TextFieldButton, Skeleton, Loading} from '@montage-ui/core';
import {IconChevronRight, IconRefresh, IconLink} from '@montage-ui/icon';
import {call, errorText} from './api';
import type {Route} from './App';
import {
  browserAct, looksLikeUrl, openArticleUrl, openSourceHome, relativeTime, useBrowserState, useQueuedArticleOpen,
  type FeedItemView, type SourcesState, type TodayResult,
} from './articlesApi';
import {SourceIcon} from './SourcePicker';
import './articles.css';

type Today = {status: 'loading' | 'ready' | 'failed'; data: TodayResult | null; refreshing: boolean};

/**
 * 홈의 기사 부분(안드로이드 HomeScreen의 오늘의 기사 + 직접 골라 읽기).
 * 오늘의 기사: 고른 매체의 공식 RSS → 대표 1편 + 후보 4편(이미 읽은 기사 제외, 하루 동안 같은 목록). 사용자가 홈을 열 때만 받는다.
 * 기사를 누르면 앱 안 브라우저(셸)가 본문을 가져와 저장하고 읽기 화면으로 연다.
 */
export function TodayArticles({go}: {go: (r: Route) => void}) {
  const [today, setToday] = useState<Today>({status: 'loading', data: null, refreshing: false});
  const [sources, setSources] = useState<SourcesState | null>(null);
  const [error, setError] = useState<string | null>(null);
  const alive = useRef(true);
  useEffect(() => () => { alive.current = false; }, []);

  async function load(refresh: boolean) {
    setToday(t => ({...t, refreshing: true, status: t.data ? t.status : 'loading'}));
    try {
      const r = await call<TodayResult>('today', {refresh});
      if (alive.current) setToday({status: 'ready', data: r, refreshing: false});
    } catch {
      if (alive.current) setToday(t => ({status: t.data ? 'ready' : 'failed', data: t.data, refreshing: false}));
    }
  }

  useEffect(() => {
    void call<SourcesState>('sources.state').then(setSources).catch(() => {});
    // 마지막 결과를 먼저 보여 주고(네트워크 없이) 오늘 목록을 받는다.
    void call<TodayResult>('today', {cachedOnly: true}).then(r => { if (alive.current && r.picks) setToday(t => t.data ? t : {status: 'ready', data: r, refreshing: true}); }).catch(() => {});
    void load(false);
  }, []);

  async function open(run: () => Promise<{articleId: number} | null>) {
    setError(null);
    try {
      const r = await run();
      if (r) go({name: 'reader', articleId: r.articleId});
    } catch (e) { setError(errorText(e)); }
  }
  // 브라우저 확장 "이 기사 Gloss로 열기"(gloss://open)를 확인한 주소: 붙여 넣은 링크와 같은 길로 연다.
  useQueuedArticleOpen(url => void open(() => openArticleUrl(url)));

  const picks = today.data?.picks;
  const empty = today.status === 'ready' && today.data?.hasSources && (!picks || (!picks.featured && picks.others.length === 0));
  return <>
    <section className="home-section">
      <div className="section-title-row">
        <h2>오늘의 기사</h2>
        {today.data?.hasSources && <div className="section-title-side">
          {picks?.fetchedAt ? <span className="muted small">{relativeTime(picks.fetchedAt) === '방금' ? '방금 받음' : `${relativeTime(picks.fetchedAt)} 받음`}</span> : null}
          <TextButton size="small" color="assistive" disabled={today.refreshing} onClick={() => void load(true)}
            leadingContent={today.refreshing ? <span className="spin"><Loading size={14} variant="circular"/></span> : <IconRefresh width={16} height={16}/>}>다른 기사</TextButton>
        </div>}
      </div>
      {error && <p className="error-text" role="alert">{error}</p>}
      {today.status === 'loading' && <TodaySkeleton/>}
      {today.status === 'failed' && <EmptyCard title="기사를 가져오지 못했어요" desc="인터넷 연결을 확인한 뒤 다시 시도해 주세요. 저장해 둔 기사는 아래에서 열 수 있어요." action="다시 시도" onAction={() => void load(false)}/>}
      {today.status === 'ready' && !today.data?.hasSources && <EmptyCard title="아직 고른 매체가 없어요" desc="읽을 매체를 고르면 매일 기사를 골라 드려요." action="매체 고르기" onAction={() => go({name: 'settings'})}/>}
      {empty && <EmptyCard title="새 기사를 찾지 못했어요" desc="고른 기사를 모두 읽었거나 피드가 비어 있어요. 아래에서 매체 홈을 직접 둘러볼 수 있어요." action="다시 찾기" onAction={() => void load(true)}/>}
      {picks?.featured && <FeaturedCard item={picks.featured} onOpen={() => void open(() => openArticleUrl(picks.featured!.url))}/>}
      {picks && picks.others.length > 0 && <ul className="pick-list">
        {picks.others.map(item => <li key={item.url}><CandidateRow item={item} onOpen={() => void open(() => openArticleUrl(item.url))}/></li>)}
      </ul>}
    </section>
    <BrowseSection sources={sources} onOpenUrl={text => open(() => openArticleUrl(text))} onOpenSource={id => void open(() => openSourceHome(id))}/>
    <OpeningOverlay/>
  </>;
}

function FeaturedCard({item, onOpen}: {item: FeedItemView; onOpen: () => void}) {
  return <button className="featured-card" onClick={onOpen}>
    <span className="featured-meta">
      <SourceIcon source={{id: item.sourceId, initial: item.sourceName.slice(0, 1)}} size={22}/>
      <strong>{item.sourceName}</strong>{item.topic && <span>· {item.topic}</span>}
      {item.savedId != null && <span className="read-tag">읽음</span>}
    </span>
    <span className="featured-title">{item.title}</span>
    {item.summary && <span className="featured-summary">{item.summary}</span>}
    <span className="featured-foot"><span className="go">읽으러 가기</span>{item.publishedAt && <span className="muted small">{relativeTime(item.publishedAt)}</span>}</span>
  </button>;
}

function CandidateRow({item, onOpen}: {item: FeedItemView; onOpen: () => void}) {
  return <button className="pick-row" onClick={onOpen}>
    <SourceIcon source={{id: item.sourceId, initial: item.sourceName.slice(0, 1)}} size={28}/>
    <span className="pick-main">
      <span className="pick-title">{item.title}</span>
      <span className="pick-meta">{[item.sourceName, item.topic, item.publishedAt ? relativeTime(item.publishedAt) : null].filter(Boolean).join(' · ')}{item.savedId != null && <span className="read-tag">읽음</span>}</span>
    </span>
    <IconChevronRight width={18} height={18} className="chevron"/>
  </button>;
}

function TodaySkeleton() {
  return <div className="today-skeleton" aria-label="기사를 고르는 중">
    <div className="featured-card skeleton"><Skeleton variant="text" width="30%"/><Skeleton variant="rectangle" height={28} width="90%" radius={6}/><Skeleton variant="text" width="80%"/><Skeleton variant="text" width="60%"/></div>
    {[0, 1, 2].map(i => <div key={i} className="pick-row skeleton"><Skeleton variant="circle" width={28} height={28}/><div className="pick-main"><Skeleton variant="text" width="85%"/><Skeleton variant="text" width="30%"/></div></div>)}
  </div>;
}

function EmptyCard({title, desc, action, onAction}: {title: string; desc: string; action: string; onAction: () => void}) {
  return <div className="empty-card">
    <strong>{title}</strong>
    <p>{desc}</p>
    <Button size="small" variant="outlined" color="assistive" onClick={onAction}>{action}</Button>
  </div>;
}

/** 직접 골라 읽기: 기사 링크 붙여넣기(안드로이드의 "공유 → Gloss" 대신) + 매체 홈 둘러보기. */
function BrowseSection({sources, onOpenUrl, onOpenSource}: {sources: SourcesState | null; onOpenUrl: (text: string) => Promise<void>; onOpenSource: (id: string) => void}) {
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const ok = looksLikeUrl(text);
  async function submit() {
    if (!ok || busy) return;
    setBusy(true);
    try { await onOpenUrl(text.trim()); setText(''); } finally { setBusy(false); }
  }
  const list = sources ? [...sources.sources].sort((a, b) => Number(sources.selected.includes(b.id)) - Number(sources.selected.includes(a.id))) : [];
  return <section className="home-section">
    <h2>직접 골라 읽기</h2>
    <p className="muted small section-desc">다른 곳에서 본 영문 기사 링크를 붙여 넣거나, 매체 홈에서 기사를 골라요. 본문만 가져와 Gloss에서 읽어요.</p>
    <form className="url-form" onSubmit={e => { e.preventDefault(); void submit(); }}>
      <TextField size="medium" width="100%" placeholder="https://… 기사 주소를 붙여 넣어 주세요" value={text} aria-label="기사 주소"
        onChange={e => setText(e.target.value)} leadingContent={<IconLink width={18} height={18} className="muted"/>}
        trailingButton={<TextFieldButton type="submit" disabled={!ok} loading={busy}>열기</TextFieldButton>}/>
    </form>
    {list.length > 0 && <div className="source-chips">
      {list.map(s => <button key={s.id} className="source-chip" onClick={() => onOpenSource(s.id)} title={`${s.name} 홈 열기`}>
        <SourceIcon source={s} size={20}/><span>{s.short}</span>
      </button>)}
    </div>}
  </section>;
}

/** 앱 안 브라우저가 일하는 동안 앱 화면 위에 띄우는 안내(가져오는 중 / 브라우저 창에서 로그인 / 실패). */
function OpeningOverlay() {
  const b = useBrowserState();
  if (b.phase === 'idle') return null;
  return <div className="opening-overlay" role="dialog" aria-live="polite">
    <div className="opening-card">
      {b.phase === 'fetching' && <>
        <span className="spin big"><Loading size={28} variant="circular"/></span>
        <strong>기사를 가져오는 중…</strong>
        <span className="muted small">{b.sourceName}{b.host && b.host !== b.sourceName ? ` · ${b.host}` : ''}</span>
        <div className="button-row center">
          <TextButton color="assistive" onClick={() => void browserAct('show')}>사이트에서 직접 보기</TextButton>
          <TextButton color="assistive" onClick={() => void browserAct('close')}>취소</TextButton>
        </div>
      </>}
      {b.phase === 'browse' && <>
        <strong>브라우저 창에서 이어서 해 주세요</strong>
        <span className="muted small">{b.reason === 'PAYWALL' ? '구독 계정으로 로그인하면 본문을 가져와요. 로그인은 이 PC에 남아 다음 기사부터 바로 열려요.' : '기사를 연 뒤 창 위의 버튼을 눌러 주세요.'}</span>
        <div className="button-row center">
          <Button size="small" variant="outlined" color="assistive" onClick={() => void browserAct('show')}>창 보기</Button>
          <TextButton color="assistive" onClick={() => void browserAct('close')}>닫기</TextButton>
        </div>
      </>}
      {b.phase === 'failed' && <>
        <strong>기사를 열지 못했어요</strong>
        <span className="muted small">{b.message}</span>
        <div className="button-row center">
          <Button size="small" onClick={() => void browserAct('retry')}>다시 시도</Button>
          <Button size="small" variant="outlined" color="assistive" onClick={() => void browserAct('show')}>사이트에서 직접 보기</Button>
          <TextButton color="assistive" onClick={() => void browserAct('close')}>닫기</TextButton>
        </div>
      </>}
    </div>
  </div>;
}
