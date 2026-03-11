import path from "node:path";
import { fileURLToPath } from "node:url";
import { defineConfig } from "vite";

const __dirname = path.dirname(fileURLToPath(import.meta.url));

export default defineConfig({
  server: {
    host: "127.0.0.1",
    port: 3000,
  },
  build: {
    rollupOptions: {
      input: {
        main: path.resolve(__dirname, "index.html"),
        consent: path.resolve(__dirname, "oauth/consent/index.html"),
      },
    },
  },
  plugins: [
    {
      name: "sensact-consent-route-rewrite",
      configureServer(server) {
        server.middlewares.use((request, _response, next) => {
          const requestUrl = request.url ?? "/";
          const url = new URL(requestUrl, "http://127.0.0.1:3000");
          if (url.pathname === "/oauth/consent") {
            url.pathname = "/oauth/consent/";
            request.url = `${url.pathname}${url.search}`;
          }

          next();
        });
      },
    },
  ],
});
