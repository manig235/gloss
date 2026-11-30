// 앱 안 브라우저 창의 도구 막대(dist/browser.html)만 쓰는 창구. 사이트 쪽에는 preload가 없다.
const {contextBridge, ipcRenderer} = require('electron');
contextBridge.exposeInMainWorld('glossBrowser', {
  get: () => ipcRenderer.invoke('browser-get'),
  act: name => ipcRenderer.invoke('browser-act', name),
  onState: callback => { const h = (_, st) => callback(st); ipcRenderer.on('browser-state', h); return () => ipcRenderer.removeListener('browser-state', h); },
});
