import {Button, TextButton} from '@montage-ui/core';
import type {AppState} from './api';
import {Account} from './Account';

/**
 * 첫 실행. 안드로이드 순서는 환영 → 매체 → 주제 → 알림 → 로그인 → 오늘의 기사. PC는 알림이 없고 매체·주제는 기사 담당이 단계를 더한다.
 * 지금: 환영 + ChatGPT 로그인(건너뛸 수 있음, 설정에서 다시).
 */
export function Onboarding({state, onDone}: {state: AppState; onDone: () => void}) {
  const loggedIn = state.auth.state === 'loggedIn';
  return <div className="onboarding">
    <div className="onboarding-card">
      <img src="./gloss.svg" alt="" width={56} height={56}/>
      <h1>영어 기사로 단어 공부</h1>
      <p className="muted">모르는 단어를 누르면 문맥 뜻이 뜨고, 단어장에 넣은 단어는 그 기사 문장으로 복습해요.</p>
      <Account state={state}/>
      <div className="button-row end">
        {loggedIn ? <Button size="large" onClick={onDone}>시작하기</Button> : <TextButton onClick={onDone}>나중에 할게요</TextButton>}
      </div>
    </div>
  </div>;
}
