import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryHistory } from "@tanstack/react-router";
import { render } from "@testing-library/react";
import { AppRouter } from "@/app/router";
import { ThemeProvider } from "@/theme/ThemeProvider";

/** Whole app at a path; the caller's test file mocks react-oidc-context. */
export function renderApp(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <ThemeProvider>
        <AppRouter history={createMemoryHistory({ initialEntries: [path] })} />
      </ThemeProvider>
    </QueryClientProvider>,
  );
}
