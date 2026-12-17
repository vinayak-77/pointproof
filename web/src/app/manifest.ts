import type { MetadataRoute } from "next";

// Installable to the home screen (F3-S2). Colours are the Ledger paper and accent tokens.
export default function manifest(): MetadataRoute.Manifest {
  return {
    name: "PointProof",
    short_name: "PointProof",
    description: "Which card to use, with the bank's own words behind every number.",
    start_url: "/wallet",
    display: "standalone",
    background_color: "#F7F5F0",
    theme_color: "#0E5E4A",
    icons: [
      { src: "/icon-192.png", sizes: "192x192", type: "image/png" },
      { src: "/icon-512.png", sizes: "512x512", type: "image/png" },
      { src: "/icon-512.png", sizes: "512x512", type: "image/png", purpose: "maskable" },
      { src: "/icon.svg", sizes: "any", type: "image/svg+xml" },
    ],
  };
}
