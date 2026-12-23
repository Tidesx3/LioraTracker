import react from '@vitejs/plugin-react'
import { defineConfig, type Plugin } from 'vite'

/** The server's own icon, which it has anyway for its pages. */
const icon: Plugin = {
  name: 'icon',
  transformIndexHtml: () => [{ tag: 'link', attrs: { rel: 'icon', type: 'image/png', href: '/web/logo.png' } }],
}

// "demo" is Liora with made-up training and no server: for designing, and for looking at it before there's one.
export default defineConfig(({ mode }) => ({
  plugins: [react(), mode !== 'demo' && icon],
  base: './',
  build: {
    outDir: mode === 'demo' ? 'build/demo' : 'build/site',
    emptyOutDir: true,
    assetsInlineLimit: 0,
  },
  // Sora and the logo are the app's own files.
  server: { port: 5470, fs: { allow: ['..'] } },
}))
