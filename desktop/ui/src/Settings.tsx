import {useEffect, useState} from 'react';
import {Button, Select, Option, Switch} from '@montage-ui/core';
import {call, control, type AppState} from './api';
import {Account} from './Account';
import {ArticleSettings} from './ArticleSettings';

type Model = {model: string; displayName: string; isDefault: boolean};

/** 설정: ChatGPT 로그인, AI 모델(기본 "자동" = 쓸 수 있는 모델 중 가장 빠른 것), 매체·주제, 버전·업데이트. 알림 설정은 PC에 없다(스펙). */
export function Settings({state}: {state: AppState}) {
  const [models, setModels] = useState<Model[]>([]);
  const [loadingModels, setLoadingModels] = useState(false);
  const [updateText, setUpdateText] = useState<string | null>(null);
  const loggedIn = state.auth.state === 'loggedIn';
  useEffect(() => {
    if (!loggedIn) { setModels([]); return; }
    setLoadingModels(true);
    void call<Model[]>('models.list').then(setModels).catch(() => setModels([])).finally(() => setLoadingModels(false));
  }, [loggedIn]);

  return <div className="page settings">
    <header className="page-header"><h1>설정</h1></header>
    <section className="settings-section">
      <h2>ChatGPT 계정</h2>
      <Account state={state}/>
    </section>
    <section className="settings-section">
      <h2>AI 모델</h2>
      <p className="muted">자동은 이 계정이 쓸 수 있는 모델 중 가장 빠른 것을 낮은 추론 강도로 써요. 문장 해설만 한 단계 높게.</p>
      <Select size="medium" width="320px" value={state.settings.model ?? 'auto'} disabled={!loggedIn || loadingModels}
        onChange={v => void call('settings.set', {settings: {model: v === 'auto' ? null : v}})}>
        <Option value="auto">자동(추천)</Option>
        {models.map(m => <Option key={m.model} value={m.model}>{m.displayName}</Option>)}
        {state.settings.model && !models.some(m => m.model === state.settings.model) && <Option value={state.settings.model}>{state.settings.model}</Option>}
      </Select>
      {!loggedIn && <p className="muted small">로그인하면 다른 모델도 고를 수 있어요.</p>}
    </section>
    <ArticleSettings/>
    <section className="settings-section">
      <h2>책</h2>
      <label className="switch-row">
        <span><strong>성경 각주 표시</strong><span className="muted small">본문에 작은 글자(a, b…)로 표시하고, 누르면 대체 번역·관련 구절을 보여 줘요.</span></span>
        <Switch checked={state.settings.showBibleNotes !== false} onCheckedChange={v => void call('settings.set', {settings: {showBibleNotes: v}})}/>
      </label>
    </section>
    <section className="settings-section">
      <h2>정보</h2>
      <p className="muted">Gloss {state.version} · {state.platform} · Codex {state.codex.available ? 'rust-v0.170.0' : '없음'}</p>
      <p className="muted small">데이터는 이 PC에만 저장돼요(휴대폰과 자동 동기화 없음). 단어장은 단어장 화면에서 파일로 옮길 수 있어요.</p>
      <div className="button-row">
        <Button size="small" variant="outlined" color="assistive" onClick={() => void control<{text: string}>('checkUpdate').then(r => setUpdateText(r.text)).catch(() => setUpdateText('업데이트를 확인하지 못했어요.'))}>업데이트 확인</Button>
      </div>
      {updateText && <p className="notice" role="status">{updateText}</p>}
    </section>
  </div>;
}
