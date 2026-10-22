import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

// `npm run dev` serves the Console on :5173 and passes API calls to a Core on :8080
// (./gradlew :argos-core:bootTestRun). The Core serves the built Console itself in production.
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    proxy: { "/api": "http://localhost:8080" },
  },
  build: {
    outDir: "dist",
    // Everything stays a file: the Core's Content-Security-Policy allows no inline data for fonts or scripts.
    assetsInlineLimit: 0,
  },
});
