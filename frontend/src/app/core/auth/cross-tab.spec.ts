import { announceLogout, onLogoutElsewhere, withRefreshLock } from './cross-tab';

describe('cross-tab', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  describe('withRefreshLock', () => {
    it('should run the refresh inside the shared browser lock', async () => {
      const request = vi.fn((_name: string, callback: () => Promise<string>) => callback());
      vi.stubGlobal('navigator', { locks: { request } });

      const result = await withRefreshLock(async () => 'novo-token');

      expect(result).toBe('novo-token');
      expect(request).toHaveBeenCalledWith('stockflow-refresh', expect.any(Function));
    });

    it('should run the refresh directly when the browser has no locks', async () => {
      vi.stubGlobal('navigator', {});

      await expect(withRefreshLock(async () => 'novo-token')).resolves.toBe('novo-token');
    });

    it('should propagate the failure of the refresh', async () => {
      vi.stubGlobal('navigator', {});

      await expect(withRefreshLock(() => Promise.reject(new Error('recusada')))).rejects.toThrow(
        'recusada',
      );
    });
  });

  describe('logout broadcast', () => {
    it('should tell the other tabs and let them react', async () => {
      const received = new Promise<void>((resolve) => {
        const stop = onLogoutElsewhere(() => {
          stop();
          resolve();
        });
      });

      announceLogout();

      await expect(received).resolves.toBeUndefined();
    });

    it('should stop listening when asked', async () => {
      const callback = vi.fn();
      const stop = onLogoutElsewhere(callback);
      stop();

      announceLogout();
      await new Promise((resolve) => setTimeout(resolve, 20));

      expect(callback).not.toHaveBeenCalled();
    });

    it('should do nothing when the browser has no broadcast channel', () => {
      vi.stubGlobal('BroadcastChannel', undefined);

      expect(() => announceLogout()).not.toThrow();
      expect(() => onLogoutElsewhere(vi.fn())()).not.toThrow();
    });
  });
});
