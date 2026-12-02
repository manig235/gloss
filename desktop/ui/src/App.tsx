import {useEffect, useState} from 'react';
import {Button, Loading, Modal, ModalContainer, ModalHeading} from '@montage-ui/core';
import {IconHome, IconBook, IconSetting, IconRefresh} from '@montage-ui/icon';
import {call, control, errorText, useAppState, useShellState, type AppState, type InboundLink} from './api';
import {queueArticleOpen} from './articlesApi';
import {Home} from './Home';
import {Reader} from './Reader';
import {Vocab} from './Vocab';
import {Review} from './Review';
import {Settings} from './Settings';
import {Onboarding} from './Onboarding';
import {QuickMeaning} from './QuickMeaning';
import {BookDetail, BibleHome, BibleBook} from './Books';

/** 화면 이동. 기사 담당은 {name:'reader', articleId}, 책 담당은 새 이름('book' 등)을 더한다. */
export type Route =
  | {name: 'home'}
  | {name: 'reader'; articleId: number}
  | {name: 'vocab'}
  | {name: 'review'}
  | {name: 'settings'}
  // 책(Books.tsx): 상세·목차, 읽기(장 0부터·장 안 문단, 없으면 읽던 위치), 성경 첫 화면·권의 장 격자.
  | {name: 'book'; slug: string}
  | {name: 'bookRead'; slug: string; chapter?: number; paragraph?: number}
  | {name: 'bible'}
  | {name: 'bibleBook'; code: string};

export function App() {
  const state = useAppState();
  const shell = useShellState();
  const [route, setRoute] = useState<Route>({name: 'home'});
  // 뒤로 가기(책 화면들): 지나온 화면. 메뉴로 옮기면 비운다.
  const [history, setHistory] = useState<Route[]>([]);
  const go = (r: Route) => { setHistory(h => [...h, route].slice(-30)); setRoute(r); };
  const reset = (r: Route) => { setHistory([]); setRoute(r); };
  const back = () => {
    const prev = history[history.length - 1];
    setHistory(h => h.slice(0, -1));
    // 읽기 화면으로 돌아가면 처음 연 자리가 아니라 읽던 위치에서(그 사이 다른 데서 읽었을 수 있다).
    setRoute(prev ? (prev.name === 'bookRead' ? {name: 'bookRead', slug: prev.slug} : prev) : {name: 'home'});
  };
  const [skipOnboarding, setSkipOnboarding] = useState(false);
  useEffect(() => { document.title = 'Gloss'; }, []);

  if (shell.error && !state) return <Fatal message={shell.error}/>;
  if (!state) return <div className="boot"><Loading size={28}/><span>Gloss를 여는 중이에요</span></div>;
  if (!state.settings.onboardingDone && !skipOnboarding) {
    return <Onboarding state={state} onDone={() => { setSkipOnboarding(true); void call('settings.set', {settings: {onboardingDone: true}}); }}/>;
  }
  return <div className="app">
    <Sidebar state={state} route={route} go={reset}/>
    <main className="content">
      {shell.error && <div className="shell-error" role="alert">{shell.error}</div>}
      {shell.update?.available && route.name !== 'reader' && route.name !== 'bookRead' && <UpdateBanner text={shell.update.available.text}/>}
      <View state={state} route={route} go={go} back={back}/>
    </main>
    {shell.inbound && <InboundDialog link={shell.inbound}
      onRead={id => reset({name: 'reader', articleId: id})}
      onOpen={url => { queueArticleOpen(url); reset({name: 'home'}); }}/>}
    {/* 보낸 단어·짧은 구는 확인 창 없이 뜻 창(셸이 확인 창을 띄울 때는 뜻 창을 닫는다). */}
    {shell.quick && !shell.inbound && <QuickMeaning key={shell.quick.key} q={shell.quick} state={state}/>}
  </div>;
}

/**
 * 다른 곳(브라우저 확장·gloss:// 링크)에서 보낸 글·기사 주소. 아무 웹페이지나 이 링크를 열 수 있으니
 * 받은 것을 먼저 보여 주고, 사용자가 눌러야 저장·분석한다. 단어·짧은 구(4단어까지)는 이 창 대신 뜻 창(QuickMeaning)이 뜬다.
 */
function InboundDialog({link, onRead, onOpen}: {link: InboundLink; onRead: (articleId: number) => void; onOpen: (url: string) => void}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const words = link.kind === 'text' ? link.text.split(/\s+/).filter(w => /\p{L}/u.test(w)).length : 0;
  const dismiss = () => void control('inbound', 'dismiss');
  async function accept() {
    setBusy(true); setError(null);
    try {
      const r = await control<{id?: number; url?: string} | null>('inbound', 'accept');
      if (r?.id !== undefined) onRead(r.id);
      else if (r?.url) onOpen(r.url);
    } catch (e) { setError(errorText(e)); setBusy(false); }
  }
  return <Modal open onOpenChange={v => { if (!v && !busy) dismiss(); }}>
    <ModalContainer size="medium" sx={{padding: '24px', borderRadius: '20px'}}>
      <ModalHeading sx={{margin: 0, fontSize: '18px', fontWeight: 700}}>{link.kind === 'text' ? '다른 곳에서 보낸 글' : '이 기사를 Gloss로 열까요?'}</ModalHeading>
      {link.kind === 'text'
        ? <>
          <p className="muted small" style={{margin: '8px 0 10px'}}>{words}단어 · 읽기 화면에서 문단마다 해석하고, 누른 단어를 단어장에 넣을 수 있어요.</p>
          <div className="inbound-preview">{link.text.length > 1200 ? link.text.slice(0, 1200) + '…' : link.text}</div>
          {link.cut && <p className="muted small" style={{margin: '10px 0 0'}}>길어서 앞부분만 받았어요. 기사 전체는 브라우저 메뉴의 "이 기사 Gloss로 열기"를 쓰세요.</p>}
          {words < 8 && <p className="muted small" style={{margin: '10px 0 0'}}>문장째 골라 보내면 그 문장으로 복습해요.</p>}
        </>
        : <p className="inbound-url">{link.url}</p>}
      {error && <p className="error-text" role="alert">{error}</p>}
      <div className="button-row end" style={{marginTop: '20px'}}>
        <Button size="small" variant="outlined" color="assistive" disabled={busy} onClick={dismiss}>닫기</Button>
        <Button size="small" disabled={busy} onClick={() => void accept()}>{link.kind === 'text' ? 'Gloss로 읽기' : '열기'}</Button>
      </div>
    </ModalContainer>
  </Modal>;
}

function View({state, route, go, back}: {state: AppState; route: Route; go: (r: Route) => void; back: () => void}) {
  switch (route.name) {
    case 'home': return <Home state={state} go={go}/>;
    case 'reader': return <Reader key={route.articleId} articleId={route.articleId} state={state} onBack={() => go({name: 'home'})} onLogin={() => go({name: 'settings'})}/>;
    case 'vocab': return <Vocab state={state} go={go}/>;
    case 'review': return <Review onExit={() => go({name: 'home'})}/>;
    case 'settings': return <Settings state={state}/>;
    case 'book': return <BookDetail key={route.slug} slug={route.slug} go={go} onBack={back}/>;
    case 'bookRead': return <Reader key={`${route.slug}|${route.chapter ?? ''}|${route.paragraph ?? ''}`} book={route} state={state} onBack={back}
      onLogin={() => go({name: 'settings'})}
      onToc={(slug, bible) => go(bible ? {name: 'bibleBook', code: bible} : {name: 'book', slug})}
      onOpenBook={t => go({name: 'bookRead', ...t})}/>;
    case 'bible': return <BibleHome go={go} onBack={back}/>;
    case 'bibleBook': return <BibleBook key={route.code} code={route.code} go={go} onBack={back}/>;
  }
}

function Sidebar({state, route, go}: {state: AppState; route: Route; go: (r: Route) => void}) {
  const item = (name: Route['name'], label: string, icon: React.ReactNode, badge?: number) => {
    const selected = route.name === name || (name === 'home' && ['reader', 'book', 'bookRead', 'bible', 'bibleBook'].includes(route.name));
    return <button className={`nav-item ${selected ? 'selected' : ''}`} aria-current={selected ? 'page' : undefined} onClick={() => go({name} as Route)}>
      {icon}<span>{label}</span>{badge ? <span className="nav-badge" aria-label={`${badge}개`}>{badge}</span> : null}
    </button>;
  };
  const auth = state.auth;
  return <aside className="sidebar">
    <div className="brand"><img src="./gloss.svg" alt="" width={30} height={30}/><span>Gloss</span></div>
    <nav>
      {item('home', '홈', <IconHome width={20} height={20}/>)}
      {item('review', '복습', <IconRefresh width={20} height={20}/>, state.counts.due)}
      {item('vocab', '단어장', <IconBook width={20} height={20}/>)}
      {item('settings', '설정', <IconSetting width={20} height={20}/>)}
    </nav>
    <div className="sidebar-foot">
      <span className={`dot ${auth.state === 'loggedIn' ? 'on' : ''}`}/>
      <span>{auth.state === 'loggedIn' ? (auth.email || 'ChatGPT 연결됨') : auth.state === 'inProgress' ? '로그인하는 중' : '로그인 전 · 미리보기 분석'}</span>
    </div>
  </aside>;
}

function UpdateBanner({text}: {text: string}) {
  return <div className="update-banner"><span>{text}</span><Button size="small" variant="outlined" color="assistive" onClick={() => void window.gloss?.control('downloadUpdate')}>받기</Button></div>;
}

function Fatal({message}: {message: string}) {
  return <div className="fatal"><h2>Gloss를 시작하지 못했어요</h2><p>{message}</p></div>;
}
