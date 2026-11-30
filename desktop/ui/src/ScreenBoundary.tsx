import {Component, type ReactNode} from 'react';

/** 예상 못한 렌더링 오류에서 빈 화면 대신 다시 시도 안내를 보여 준다(영민이 0.3.1 교훈). */
export class ScreenBoundary extends Component<{children: ReactNode}, {failed: boolean}> {
  state = {failed: false};
  static getDerivedStateFromError() { return {failed: true}; }
  render() {
    if (!this.state.failed) return this.props.children;
    return <div className="fatal"><h2>화면을 그리지 못했어요</h2><p>창을 닫았다가 다시 열어 주세요.</p><button onClick={() => this.setState({failed: false})}>다시 시도</button></div>;
  }
}
