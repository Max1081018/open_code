import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'app.openstream',
  appName: 'OpenStream',
  webDir: 'dist',
  android: {
    // Media in the WebView may start without a tap (the player falls back to muted otherwise).
    // allowMixedContent stays off: everything is HTTPS.
    backgroundColor: '#0b0b0f',
  },
  server: { androidScheme: 'https' },
};

export default config;
