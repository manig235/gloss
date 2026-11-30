const {contextBridge, ipcRenderer} = require('electron');
contextBridge.exposeInMainWorld('gloss', {
  call: (action, params) => ipcRenderer.invoke('call', action, params || {}),
  control: (action, value) => ipcRenderer.invoke('control', action, value),
  getShell: () => ipcRenderer.invoke('get-shell'),
  onEvent: callback => { const h = (_, m) => callback(m.name, m.data); ipcRenderer.on('event', h); return () => ipcRenderer.removeListener('event', h); },
  onShell: callback => { const h = (_, s) => callback(s); ipcRenderer.on('shell', h); return () => ipcRenderer.removeListener('shell', h); },
});
