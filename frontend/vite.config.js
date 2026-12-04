import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const apiPort = env.API_PORT || '8081';

  return {
    plugins: [react()],
    server: {
      proxy: {
        '/health': `http://localhost:${apiPort}`,
        '/sessions': `http://localhost:${apiPort}`,
        '/students': `http://localhost:${apiPort}`,
        '/tools': `http://localhost:${apiPort}`,
      },
    },
  };
});
