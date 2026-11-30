// 앱 안 브라우저 창 위쪽의 도구 막대(electron/browser.cjs가 dist/browser.html로 띄운다). 사이트 내용은 읽지 않는다.
import {useEffect, useState} from 'react';
import {createRoot} from 'react-dom/client';
import {Button, IconButton, ThemeProvider} from '@montage-ui/core';
import {IconArrowLeft, IconClose, IconLock, IconCircleInfo, IconRefresh, IconDocumentText} from '@montage-ui/icon';
import '@montage-ui/core/global.css';
import '@montage-ui/core/theme.css';
import '../styles.css';
import './bar.css';
import type {BrowserState} from '../articlesApi';

type Act = 'extract' | 'login' | 'back' | 'reload' | 'close';
declare global { interface Window { glossBrowser?: {get: () => Promise<BrowserState>; act: (name: Act) => Promise<void>; onState: (cb: (s: BrowserState) => void) => () => void} } }

const act = (name: Act) => void window.glossBrowser?.act(name).catch(() => {});

/** 안드로이드 ArticleLoadScreen의 Banner·BottomAction과 같은 말. */
function banner(s: BrowserState): {icon: React.ReactNode; title: string; body: string | null} {
  switch (s.reason) {
    case 'PAYWALL': return {icon: <IconLock width={18} height={18}/>, title: s.canLogin ? '구독 계정 로그인이 필요해요' : "로그인한 뒤 '본문 가져오기'를 눌러 주세요", body: s.note ?? null};
    case 'NOT_ARTICLE': return {icon: <IconCircleInfo width={18} height={18}/>, title: "기사를 연 뒤 '이 기사 읽기'를 눌러 주세요", body: null};
    case 'SLOW': return {icon: <IconCircleInfo width={18} height={18}/>, title: "기사가 다 보이면 '본문 가져오기'를 눌러 주세요", body: null};
    default: return {icon: <IconDocumentText width={18} height={18}/>, title: "읽고 싶은 기사를 열고 '이 기사 읽기'를 눌러 주세요", body: null};
  }
}

function Bar() {
  const [s, setS] = useState<BrowserState>({phase: 'idle'});
  useEffect(() => {
    if (!window.glossBrowser) return;
    const stop = window.glossBrowser.onState(setS);
    void window.glossBrowser.get().then(setS).catch(() => {});
    return stop;
  }, []);
  useEffect(() => { document.title = s.sourceName || 'Gloss 브라우저'; }, [s.sourceName]);
  const b = banner(s);
  const extractLabel = s.reason === 'MANUAL' || s.reason === 'NOT_ARTICLE' || !s.reason ? '이 기사 읽기' : '본문 가져오기';
  return <div className="bbar">
    <div className="bbar-left">
      <IconButton aria-label="뒤로" disabled={!s.canGoBack} onClick={() => act('back')}><IconArrowLeft width={20} height={20}/></IconButton>
      <IconButton aria-label="새로 고침" onClick={() => act('reload')}><IconRefresh width={18} height={18}/></IconButton>
      <div className="bbar-site"><strong>{s.sourceName || '기사'}</strong>{s.host && s.host !== s.sourceName && <span>{s.host}</span>}</div>
    </div>
    <div className={`bbar-banner ${s.message ? 'toast' : ''}`} role="status">
      {s.message ? <span className="bbar-title">{s.message}</span> : <>
        <span className="bbar-icon">{b.icon}</span>
        <span className="bbar-text"><span className="bbar-title">{b.title}</span>{b.body && <span className="bbar-body">{b.body}</span>}</span>
      </>}
    </div>
    <div className="bbar-right">
      {s.reason === 'PAYWALL' && s.canLogin && <Button size="small" variant="outlined" color="assistive" onClick={() => act('login')}>로그인</Button>}
      <Button size="small" loading={!!s.extracting} onClick={() => act('extract')}>{extractLabel}</Button>
      <IconButton aria-label="닫기" onClick={() => act('close')}><IconClose width={20} height={20}/></IconButton>
    </div>
    {s.loading && <div className="bbar-progress" aria-hidden/>}
  </div>;
}

createRoot(document.getElementById('root')!).render(<ThemeProvider enableDarkMode><Bar/></ThemeProvider>);
