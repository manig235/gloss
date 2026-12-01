// 기사 기능(매체·주제·오늘의 기사·앱 안 브라우저)의 타입과 작은 도우미. 백엔드는 DesktopArticles.kt, 셸은 electron/browser.cjs.
import {useEffect, useRef, useState} from 'react';
import {call, control, useBackendEvent} from './api';

export type SourceInfo = {id: string; name: string; short: string; homepage: string; paid: boolean; note: string | null; initial: string; hasFeeds: boolean; topics: string[]};
export type TopicInfo = {id: string; name: string};
export type SourcesState = {sources: SourceInfo[]; topics: TopicInfo[]; selected: string[]; common: string[]; overrides: Record<string, string[]>};

export type FeedItemView = {url: string; title: string; summary: string | null; sourceId: string; sourceName: string; topic: string | null; publishedAt: number | null; savedId: number | null};
export type TodayResult = {hasSources: boolean; picks: {featured: FeedItemView | null; others: FeedItemView[]; fetchedAt: number} | null};

export type BrowserReason = 'PAYWALL' | 'NOT_ARTICLE' | 'SLOW' | 'MANUAL';
export type BrowserState = {
  phase: 'idle' | 'fetching' | 'browse' | 'failed'; reason?: BrowserReason | null; message?: string | null; sourceName?: string; host?: string;
  paid?: boolean; note?: string | null; canLogin?: boolean; canGoBack?: boolean; loading?: boolean; extracting?: boolean; manual?: boolean;
};

export const getSources = () => call<SourcesState>('sources.state');
export const setSources = (params: {selected?: string[]; topics?: string[]; override?: {sourceId: string; topics: string[] | null}}) => call<SourcesState>('sources.set', params);

type SourcesChange = Parameters<typeof setSources>[0];

/**
 * 매체 정보·선택(처음엔 요청, 바꾸면 응답으로 갱신). 바꾸기는 줄 세워 하나씩, 늘 최신 상태에서 계산한다
 * (빠르게 여러 매체를 눌러도 앞의 선택이 사라지지 않게).
 */
export function useSources(): [SourcesState | null, (change: (s: SourcesState) => SourcesChange | null) => void] {
  const [state, setState] = useState<SourcesState | null>(null);
  const latest = useRef<SourcesState | null>(null);
  const queue = useRef<Promise<void>>(Promise.resolve());
  useEffect(() => { void getSources().then(s => { latest.current = s; setState(s); }).catch(() => {}); }, []);
  const update = (change: (s: SourcesState) => SourcesChange | null) => {
    queue.current = queue.current.then(async () => {
      const cur = latest.current; if (!cur) return;
      const params = change(cur); if (!params) return;
      const next = await setSources(params);
      latest.current = next; setState(next);
    }).catch(() => {});
  };
  return [state, update];
}

// 파비콘: 백엔드가 매체 사이트에서 받아 data: 주소로 준다(앱 화면은 네트워크가 막혀 있다). 앱이 켜져 있는 동안 기억한다.
const favicons = new Map<string, Promise<string | null>>();
export function useFavicon(sourceId: string): string | null {
  const [data, setData] = useState<string | null>(null);
  useEffect(() => {
    let alive = true;
    if (!favicons.has(sourceId)) favicons.set(sourceId, call<{data: string | null}>('sources.favicon', {sourceId}).then(r => r.data).catch(() => null));
    void favicons.get(sourceId)!.then(d => { if (alive) setData(d); });
    return () => { alive = false; };
  }, [sourceId]);
  return data;
}

/** 다른 곳(gloss://open)에서 받아 사용자가 "열기"를 누른 기사 주소. 홈의 기사 영역이 받아서 연다(진행 화면도 거기에). */
let queuedOpen: string | null = null;
const queueListeners = new Set<() => void>();
export function queueArticleOpen(url: string) { queuedOpen = url; queueListeners.forEach(f => f()); }
export function useQueuedArticleOpen(handler: (url: string) => void) {
  useEffect(() => {
    const take = () => { const url = queuedOpen; queuedOpen = null; if (url) handler(url); };
    take();
    queueListeners.add(take);
    return () => { queueListeners.delete(take); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
}

/** 기사 주소(붙여 넣은 글)를 앱 안 브라우저로 열어 본문을 가져온다. 저장되면 기사 id, 닫으면 null. */
export const openArticleUrl = (text: string) => control<{articleId: number} | null>('openArticle', text);
/** 매체 홈을 앱 안 브라우저로 연다(직접 골라 읽기). */
export const openSourceHome = (sourceId: string) => control<{articleId: number} | null>('openSource', sourceId);
export const browserAct = (name: 'extract' | 'login' | 'back' | 'reload' | 'retry' | 'show' | 'external' | 'close') => control<BrowserState>('browser', name);

/** 앱 안 브라우저 상태(셸의 "browser" 알림). */
export function useBrowserState(): BrowserState {
  const [state, setState] = useState<BrowserState>({phase: 'idle'});
  useBackendEvent('browser', (s: BrowserState) => setState(s), []);
  return state;
}

/** "3시간 전" 같은 상대 시각(안드로이드 HomeLogic.relativeTime과 같은 말투). */
export function relativeTime(then: number, now = Date.now()): string {
  const diff = now - then;
  if (diff < 60000) return '방금';
  if (diff < 3600000) return `${Math.floor(diff / 60000)}분 전`;
  const a = new Date(then), b = new Date(now);
  const days = Math.round((new Date(b.getFullYear(), b.getMonth(), b.getDate()).getTime() - new Date(a.getFullYear(), a.getMonth(), a.getDate()).getTime()) / 86400000);
  if (days <= 0) return `${Math.floor(diff / 3600000)}시간 전`;
  if (days === 1) return '어제';
  if (days < 7) return `${days}일 전`;
  return a.getFullYear() === b.getFullYear() ? `${a.getMonth() + 1}월 ${a.getDate()}일` : `${a.getFullYear()}년 ${a.getMonth() + 1}월 ${a.getDate()}일`;
}

/** 주소처럼 보이는가(입력칸 버튼 활성화용; 실제 확인은 백엔드 normalizeInput). */
export const looksLikeUrl = (text: string) => /https?:\/\/\S+/.test(text) || /^[\w.-]+\.[a-z]{2,}(\/\S*)?$/i.test(text.trim());
