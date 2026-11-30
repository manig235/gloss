// UI ↔ Electron 셸 ↔ JVM 백엔드(stdio JSON) 사이의 얇은 창구와 공유 타입.
import {useEffect, useState} from 'react';

export type AuthState =
  | {state: 'loggedOut'}
  | {state: 'inProgress'; url: string | null; code: string | null}
  | {state: 'loggedIn'; email: string | null; plan: string | null}
  | {state: 'error'; message: string};

export type AppState = {
  version: string;
  platform: string;
  codex: {available: boolean; phase: string; detail: string | null};
  analyzer: 'codex' | 'offline';
  auth: AuthState;
  settings: {model: string | null; homeTab: number; onboardingDone: boolean; skipTopN: number};
  counts: {due: number; vocab: number};
};

export type UpdateInfo = {version: string; url: string; releaseUrl: string; text: string; notes: string};
export type ShellState = {
  error: string | null;
  version: string;
  update: {available: UpdateInfo | null; checking: boolean; error: string | null} | null;
};

export type ArticleSummary = {id: number; title: string; url: string; sourceId: string; sourceName: string; byline: string | null; publishedAt: number | null; fetchedAt: number; readAt: number | null; paragraphs: number};

export type ParagraphView = {index: number; text: string; state: string; heading: boolean; tokens: number[]; deck: number[]; markers: number[]};
export type ReaderView = {head: {title: string; sourceName: string; meta: string | null}; article: {id: number; url: string; title: string} | null; paragraphs: ParagraphView[]};

export type WordInfo = {surface: string; lemma: string; isPhrase: boolean; meaningKo: string; pos: string | null; ipa: string | null; synonyms: string[]; antonyms: string[]; exampleEn: string | null; exampleKo: string | null; hasDetails: boolean};
export type SaveStatus = 'NotSaved' | 'Created' | 'Existing' | 'Reencountered' | 'Skipped';
export type WordView = {
  surface: string; lemma: string; isPhrase: boolean; ipa: string | null; pos: string | null; form: string | null;
  info: WordInfo | null; dict: {headword: string; senses: {pos: string | null; ko: string}[]} | null;
  preAnalyzed: boolean; error: string | null; needsLogin: boolean; save: SaveStatus | null; canAdd: boolean; detailsLoading: boolean;
};
export type PopupView = {
  key: number; kind: 'word' | 'sentence'; paragraph: number; highlight: [number, number];
  sentence: {start: number; end: number; text: string; translation: string | null; explanation: string | null; loading: boolean; error: string | null};
  word?: WordView;
};

export type CardView = {
  id: number; answer: string; lemma: string; isPhrase: boolean; meaningKo: string; pos: string | null; ipa: string | null;
  synonyms: string[]; antonyms: string[]; sentence: string; answerStart: number; answerEnd: number; form: string | null;
  source: string | null; url: string | null; createdAt: number; due: number; dueText: string; isDue: boolean; state: string; reps: number;
};

export type ReviewQuestion = {id: number; before: string; after: string; meaning: string; pos: string | null; form: string | null; source: string | null; targets: string[]; lengths: number[]; first: string};
export type ReviewState = {
  phase: 'idle' | 'empty' | 'asking' | 'feedback' | 'summary';
  total: number; done: number; hintUsed: boolean;
  empty?: {hasCards: boolean; nextDue: number | null; nextDueText: string | null; nextDueCount: number};
  card?: ReviewQuestion;
  result?: {typed: string; answer: string; outcome: 'CORRECT' | 'TYPO' | 'WRONG'; rating: string; correct: boolean; nextDueText: string};
  summary?: {reviewed: number; firstTryCorrect: number; nextDueText: string | null; attempts: {answer: string; meaning: string; typed: string; outcome: string; rating: string}[]};
};

type Bridge = {
  call: (action: string, params?: Record<string, unknown>) => Promise<unknown>;
  control: (action: string, value?: unknown) => Promise<unknown>;
  getShell: () => Promise<ShellState>;
  onEvent: (callback: (name: string, data: unknown) => void) => () => void;
  onShell: (callback: (state: ShellState) => void) => () => void;
};

declare global { interface Window { gloss?: Bridge } }

function bridge(): Bridge {
  if (!window.gloss) throw new Error('데스크톱 앱에서 실행해 주세요.');
  return window.gloss;
}

export function call<T = unknown>(action: string, params: Record<string, unknown> = {}): Promise<T> {
  return bridge().call(action, params) as Promise<T>;
}

export function control<T = unknown>(action: string, value?: unknown): Promise<T> {
  return bridge().control(action, value) as Promise<T>;
}

/** 백엔드 알림 구독. */
export function useBackendEvent(name: string, handler: (data: any) => void, deps: unknown[] = []) {
  useEffect(() => {
    if (!window.gloss) return;
    return window.gloss.onEvent((n, data) => { if (n === name) handler(data); });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
}

/** 앱 상태(로그인·설정·복습 수): 처음엔 요청, 이후엔 "state" 알림으로 갱신. */
export function useAppState(): AppState | null {
  const [state, setState] = useState<AppState | null>(null);
  useEffect(() => {
    if (!window.gloss) return;
    const stop = window.gloss.onEvent((n, data) => { if (n === 'state') setState(data as AppState); });
    void call<AppState>('app.state').then(setState).catch(() => {});
    return stop;
  }, []);
  return state;
}

export function useShellState(): ShellState {
  const [state, setState] = useState<ShellState>({error: null, version: '', update: null});
  useEffect(() => {
    if (!window.gloss) { setState(s => ({...s, error: '데스크톱 앱에서 실행해 주세요.'})); return; }
    const stop = window.gloss.onShell(setState);
    void window.gloss.getShell().then(setState).catch(() => {});
    return stop;
  }, []);
  return state;
}

export function errorText(e: unknown): string {
  const raw = e instanceof Error ? e.message : String(e);
  // Electron은 "Error invoking remote method 'call': Error: …" 형태로 감싼다.
  return raw.replace(/^Error invoking remote method '[^']+': (Error: )?/, '');
}
