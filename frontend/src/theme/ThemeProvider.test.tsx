import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ThemeProvider } from "./ThemeProvider";
import { ThemeToggle } from "./ThemeToggle";
import { useTheme } from "./useTheme";

type Listener = (e: { matches: boolean }) => void;

function mockSystem(initialDark: boolean) {
  let dark = initialDark;
  const listeners = new Set<Listener>();
  vi.stubGlobal("matchMedia", (query: string) => ({
    get matches() {
      return query.includes("dark") && dark;
    },
    media: query,
    addEventListener: (_: string, l: Listener) => listeners.add(l),
    removeEventListener: (_: string, l: Listener) => listeners.delete(l),
  }));
  return (next: boolean) => {
    dark = next;
    act(() => listeners.forEach((l) => l({ matches: next })));
  };
}

function Probe() {
  const { theme, preference } = useTheme();
  return (
    <p>
      {preference}:{theme}
    </p>
  );
}

function renderApp() {
  return render(
    <ThemeProvider>
      <Probe />
      <ThemeToggle />
    </ThemeProvider>,
  );
}

beforeEach(() => {
  vi.unstubAllGlobals();
});

describe("ThemeProvider", () => {
  it("followsSystemUntilUserChooses", async () => {
    const setSystemDark = mockSystem(false);
    renderApp();
    expect(screen.getByText("system:light")).toBeInTheDocument();
    expect(document.documentElement.dataset.theme).toBe("light");

    setSystemDark(true);
    expect(screen.getByText("system:dark")).toBeInTheDocument();
    expect(document.documentElement.dataset.theme).toBe("dark");

    await userEvent.click(screen.getByRole("button", { name: "Light" }));
    setSystemDark(true);
    expect(screen.getByText("light:light")).toBeInTheDocument();
    expect(document.documentElement.dataset.theme).toBe("light");
  });

  it("persistsChoiceAndAppliesDataTheme", async () => {
    mockSystem(false);
    const first = renderApp();
    await userEvent.click(screen.getByRole("button", { name: "Dark" }));
    expect(localStorage.getItem("esp.theme")).toBe("dark");
    expect(document.documentElement.dataset.theme).toBe("dark");

    first.unmount();
    delete document.documentElement.dataset.theme;
    renderApp();
    expect(screen.getByText("dark:dark")).toBeInTheDocument();
    expect(document.documentElement.dataset.theme).toBe("dark");

    await userEvent.click(screen.getByRole("button", { name: "System" }));
    expect(localStorage.getItem("esp.theme")).toBeNull();
  });
});

describe("index.html theme script", () => {
  function runInlineScript() {
    // Reset first so a case cannot pass on the previous case's value.
    delete document.documentElement.dataset.theme;
    const html = readFileSync(resolve(process.cwd(), "index.html"), "utf8");
    const match = /<script id="theme-init">([\s\S]*?)<\/script>/.exec(html);
    expect(match, "inline theme-init script present").not.toBeNull();
    new Function(match![1]!)();
  }

  it("noFlashOnLoad", () => {
    mockSystem(true);
    runInlineScript();
    expect(document.documentElement.dataset.theme).toBe("dark");

    localStorage.setItem("esp.theme", "light");
    runInlineScript();
    expect(document.documentElement.dataset.theme).toBe("light");

    localStorage.removeItem("esp.theme");
    mockSystem(false);
    runInlineScript();
    expect(document.documentElement.dataset.theme).toBe("light");
  });
});
