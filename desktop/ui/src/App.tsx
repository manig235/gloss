import {useEffect, useState} from 'react';
import {Button, Loading} from '@montage-ui/core';
import {IconHome, IconBook, IconSetting, IconRefresh} from '@montage-ui/icon';
import {call, useAppState, useShellState, type AppState} from './api';
import {Home} from './Home';
import {Reader} from './Reader';
import {Vocab} from './Vocab';
import {Review} from './Review';
import {Settings} from './Settings';
import {Onboarding} from './Onboarding';

/** 화면 이동. 기사 담당은 {name:'reader', articleId}, 책 담당은 새 이름('book' 등)을 더한다. */
export type Route =
  | {name: 'home'}
  | {name: 'reader'; articleId: number}
  | {name: 'vocab'}
  | {name: 'review'}
  | {name: 'settings'};

export function App() {
  const state = useAppState();
  const shell = useShellState();
  const [route, setRoute] = useState<Route>({name: 'home'});
  const [skipOnboarding, setSkipOnboarding] = useState(false);
  useEffect(() => { document.title = 'Gloss'; }, []);

  if (shell.error && !state) return <Fatal message={shell.error}/>;
  if (!state) return <div className="boot"><Loading size={28}/><span>Gloss를 여는 중이에요</span></div>;
  if (!state.settings.onboardingDone && !skipOnboarding) {
    return <Onboarding state={state} onDone={() => { setSkipOnboarding(true); void call('settings.set', {settings: {onboardingDone: true}}); }}/>;
  }
  return <div className="app">
    <Sidebar state={state} route={route} go={setRoute}/>
    <main className="content">
      {shell.error && <div className="shell-error" role="alert">{shell.error}</div>}
      {shell.update?.available && route.name !== 'reader' && <UpdateBanner text={shell.update.available.text}/>}
      <View state={state} route={route} go={setRoute}/>
    </main>
  </div>;
}

function View({state, route, go}: {state: AppState; route: Route; go: (r: Route) => void}) {
  switch (route.name) {
    case 'home': return <Home state={state} go={go}/>;
    case 'reader': return <Reader key={route.articleId} articleId={route.articleId} state={state} onBack={() => go({name: 'home'})} onLogin={() => go({name: 'settings'})}/>;
    case 'vocab': return <Vocab state={state}/>;
    case 'review': return <Review onExit={() => go({name: 'home'})}/>;
    case 'settings': return <Settings state={state}/>;
  }
}

function Sidebar({state, route, go}: {state: AppState; route: Route; go: (r: Route) => void}) {
  const item = (name: Route['name'], label: string, icon: React.ReactNode, badge?: number) => {
    const selected = route.name === name || (name === 'home' && route.name === 'reader');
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
