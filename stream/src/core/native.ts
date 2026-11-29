/**
 * Native (Capacitor / Android APK) integration. Everything here is a no-op in a
 * browser or installed PWA, and the Capacitor plugins are only loaded when the
 * app actually runs inside the native shell.
 */
export const OAUTH_REDIRECT = 'app.openstream://auth-callback';

export function isNative(): boolean {
  return typeof window !== 'undefined' && !!(window as any).Capacitor?.isNativePlatform?.();
}

let started = false;
export async function startNative() {
  if (!isNative() || started) return;
  started = true;
  const { App } = await import('@capacitor/app');
  // Hardware back: behave like in-app back (close menus, go to previous screen),
  // and leave the app only from the first screen.
  App.addListener('backButton', ({ canGoBack }) => {
    if (canGoBack) history.back();
    else App.exitApp();
  });
  // Google sign-in returns here via the app's URL scheme.
  App.addListener('appUrlOpen', async ({ url }) => {
    if (!url.startsWith(OAUTH_REDIRECT)) return;
    const code = new URL(url.replace(OAUTH_REDIRECT, 'https://x/cb')).searchParams.get('code');
    const { Browser } = await import('@capacitor/browser');
    await Browser.close().catch(() => {});
    if (!code) return;
    const { supabase } = await import('./sync/supabase');
    const sb = await supabase();
    await sb.auth.exchangeCodeForSession(code);
  });
}

/** Google blocks OAuth inside embedded WebViews: open it in the system browser. */
export async function nativeOAuth(url: string) {
  const { Browser } = await import('@capacitor/browser');
  await Browser.open({ url, presentationStyle: 'popover' });
}
