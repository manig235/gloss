import {Button, TextButton, Loading} from '@montage-ui/core';
import {call, type AppState} from './api';

/** ChatGPT 로그인 카드(설정·첫 실행 공통). 브라우저 로그인이 기본, 안 되면 기기 코드. */
export function Account({state}: {state: AppState}) {
  const a = state.auth;
  if (!state.codex.available) return <div className="account-card">
    <p><strong>이 PC에는 AI 실행 파일이 없어요.</strong></p>
    <p className="muted">개발 실행이면 <code>python3 desktop/scripts/fetch_codex.py</code>로 받아 주세요. 그동안은 미리보기 분석으로 써 볼 수 있어요.</p>
  </div>;
  switch (a.state) {
    case 'loggedIn': return <div className="account-card">
      <p><strong>{a.email || 'ChatGPT 계정'}</strong>{a.plan && <span className="muted"> · {a.plan}</span>}</p>
      <p className="muted">기사 분석은 이 계정의 ChatGPT 사용량으로 돌아가요. 이 PC 밖으로는 토큰을 보내지 않아요.</p>
      <Button size="small" variant="outlined" color="assistive" onClick={() => void call('auth.logout')}>로그아웃</Button>
    </div>;
    case 'inProgress': return <div className="account-card">
      <p className="soft-line"><span className="spin"><Loading size={16} variant="circular"/></span>브라우저에서 로그인을 마쳐 주세요.</p>
      {a.code && <p className="login-code" aria-label="기기 코드">{a.code}</p>}
      <div className="button-row">
        {a.url && <Button size="small" variant="outlined" color="assistive" onClick={() => void call('auth.reopen')}>브라우저 다시 열기</Button>}
        <TextButton onClick={() => void call('auth.cancel')}>취소</TextButton>
      </div>
    </div>;
    default: return <div className="account-card">
      {a.state === 'error' && <p className="error-text">{a.message}</p>}
      <p className="muted">본인 ChatGPT 계정으로 이 PC에서 공식 Codex를 돌려 기사를 분석해요. API 키나 Gloss 서버는 없어요.</p>
      <div className="button-row">
        <Button size="medium" onClick={() => void call('auth.login', {device: false})}>ChatGPT로 로그인</Button>
        <Button size="medium" variant="outlined" color="assistive" onClick={() => void call('auth.login', {device: true})}>기기 코드로 로그인</Button>
      </div>
    </div>;
  }
}
