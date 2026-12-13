import "@fontsource/figtree/400.css";
import "@fontsource/figtree/500.css";
import "@fontsource/figtree/600.css";
import "@fontsource/geist-mono/400.css";
import "./styles/app.css";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { loadConfig } from "./config";
import { ThemeProvider } from "./theme/ThemeProvider";
import { ThemeToggle } from "./theme/ThemeToggle";

// Fail fast with a readable error if /config.js is wrong; Task 9 hands this to auth.
loadConfig();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <ThemeProvider>
      <main className="flex min-h-screen items-start justify-between p-6">
        <h1 className="text-lg font-medium">Ethical sourcing and provenance</h1>
        <ThemeToggle />
      </main>
    </ThemeProvider>
  </StrictMode>,
);
