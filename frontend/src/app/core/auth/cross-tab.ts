const REFRESH_LOCK = 'stockflow-refresh';
const SESSION_CHANNEL = 'stockflow-session';
const LOGOUT_MESSAGE = 'logout';

// duas abas renovando com o mesmo cookie disparariam a detecção de reuso (ct-09) e revogariam tudo
export function withRefreshLock<T>(refresh: () => Promise<T>): Promise<T> {
  const locks = globalThis.navigator?.locks;
  return locks ? locks.request(REFRESH_LOCK, refresh) : refresh();
}

export function announceLogout(): void {
  if (typeof BroadcastChannel === 'undefined') {
    return;
  }
  const channel = new BroadcastChannel(SESSION_CHANNEL);
  channel.postMessage(LOGOUT_MESSAGE);
  channel.close();
}

export function onLogoutElsewhere(callback: () => void): () => void {
  if (typeof BroadcastChannel === 'undefined') {
    return () => undefined;
  }
  const channel = new BroadcastChannel(SESSION_CHANNEL);
  channel.onmessage = (event: MessageEvent) => {
    if (event.data === LOGOUT_MESSAGE) {
      callback();
    }
  };
  return () => channel.close();
}
