import { defineConfig, type Plugin } from 'vite';
import preact from '@preact/preset-vite';
import { readFileSync } from 'node:fs';

/** Emits sw.js with the list of built shell assets to precache. */
function serviceWorker(): Plugin {
  return {
    name: 'openstream-sw',
    apply: 'build',
    generateBundle(_opts, bundle) {
      const files = Object.keys(bundle).filter((f) => /\.(js|css)$/.test(f) && !/(^|\/)(hls|dash|supabase)-/.test(f) && !f.endsWith('.map'));
      const icons = ['icon.svg', 'manifest.webmanifest', 'icons/icon-192.png', 'icons/icon-512.png'];
      const src = readFileSync(new URL('./src/sw/sw.js', import.meta.url), 'utf8')
        .replace('__VERSION__', Date.now().toString(36))
        .replace('__PRECACHE__', JSON.stringify([...files.map((f) => `./${f}`), ...icons.map((f) => `./${f}`)]));
      this.emitFile({ type: 'asset', fileName: 'sw.js', source: src });
    },
  };
}

export default defineConfig({
  plugins: [preact(), serviceWorker()],
  base: './',
  // Pre-bundle every dependency at dev-server start (no mid-session reloads when a
  // lazily loaded screen first imports one).
  optimizeDeps: {
    entries: ['index.html', 'tests/e2e/harness.html'],
    include: ['preact', 'preact/hooks', 'preact/compat', 'hls.js', 'dashjs', '@supabase/supabase-js'],
  },
  build: {
    target: 'es2019',
    // Keep the startup chunk tiny: players are split out and loaded only when needed.
    modulePreload: { polyfill: false },
    chunkSizeWarningLimit: 900,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes('node_modules/hls.js')) return 'hls';
          if (id.includes('node_modules/dashjs')) return 'dash';
          if (id.includes('node_modules/@supabase')) return 'supabase';
          return undefined;
        },
      },
    },
  },
});
