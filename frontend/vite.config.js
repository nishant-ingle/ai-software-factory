import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';
const apiTarget = process.env.VITE_API_PROXY_TARGET || 'http://localhost:8080';
export default defineConfig({plugins:[react()],test:{include:['src/**/*.test.{js,jsx,ts,tsx}'],environment:'jsdom',setupFiles:'./src/test/setup.js',restoreMocks:true},server:{proxy:{'/api':apiTarget}}});
