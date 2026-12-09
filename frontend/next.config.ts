import path from "path";
import type { NextConfig } from "next";

// The browser talks only to Next.js; /api/* is proxied to the Spring Boot backend.
// Secrets (LLM key, DB) live exclusively on the backend.
const backendUrl = process.env.BACKEND_URL ?? "http://127.0.0.1:8085";

const nextConfig: NextConfig = {
  reactStrictMode: true,
  outputFileTracingRoot: path.resolve("."),
  experimental: {
    // AI coach replies can take a while; keep the proxy open long enough.
    proxyTimeout: 180_000,
  },
  async rewrites() {
    return [{ source: "/api/:path*", destination: `${backendUrl}/api/:path*` }];
  },
};

export default nextConfig;
