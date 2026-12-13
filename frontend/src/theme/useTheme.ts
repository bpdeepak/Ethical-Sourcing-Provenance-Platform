import { createContext, useContext } from "react";

export type Preference = "system" | "light" | "dark";
export type Theme = "light" | "dark";

export type ThemeContextValue = {
  theme: Theme;
  preference: Preference;
  setPreference: (p: Preference) => void;
};

export const ThemeContext = createContext<ThemeContextValue | null>(null);

export function useTheme(): ThemeContextValue {
  const ctx = useContext(ThemeContext);
  if (!ctx) throw new Error("useTheme must be used inside <ThemeProvider>.");
  return ctx;
}
