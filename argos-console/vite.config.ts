import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

// `npm run dev` serves the Console on :5173 and passes API calls to a Core on :8080, or the one in ARGOS_CORE
// (./gradlew :argos-core:bootTestRun). In production the Core serves the built Console itself.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: { "/api": process.env.ARGOS_CORE ?? "http://localhost:8080" },
  },
  build: {
    outDir: "dist",
    // The Core's Content-Security-Policy allows no inline fonts or scripts, so every asset stays a file.
    assetsInlineLimit: 0,
    rolldownOptions: {
      output: {
        // Libraries change less often than the Console, so browsers keep them over an update.
        codeSplitting: {
          groups: [
            { name: "react", test: /node_modules[\\/](react|react-dom|scheduler|react-router|@tanstack)[\\/]/ },
            { name: "interface", test: /node_modules[\\/](@base-ui|@floating-ui|motion|motion-dom|motion-utils|framer-motion)[\\/]/ },
          ],
        },
      },
    },
  },
});
