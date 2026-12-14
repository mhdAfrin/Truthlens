import { createContext, useContext, useLayoutEffect, useState } from "react";
import { Moon, Sun } from "lucide-react";

type Mode = "light" | "dark";
const ThemeContext = createContext({ mode: "light" as Mode, toggle: () => {} });

export function ThemeProvider({ children }: { children: React.ReactNode }) {
  const [mode, setMode] = useState<Mode>(() => {
    try {
      const saved = localStorage.getItem("truthlens-theme");
      if (saved === "light" || saved === "dark") return saved;
    } catch { /* Theme remains usable when storage is unavailable. */ }
    return matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
  });
  useLayoutEffect(() => {
    document.documentElement.dataset.theme = mode;
    document.documentElement.style.colorScheme = mode;
  }, [mode]);
  function toggle() {
    const next = mode === "light" ? "dark" : "light";
    setMode(next);
    try { localStorage.setItem("truthlens-theme", next); } catch { /* Session preference still applies. */ }
  }
  return <ThemeContext.Provider value={{ mode, toggle }}>{children}</ThemeContext.Provider>;
}

export function ThemeToggle() {
  const { mode, toggle } = useContext(ThemeContext);
  const label = mode === "light" ? "Switch to dark mode" : "Switch to light mode";
  return <button type="button" className="theme-toggle" onClick={toggle} aria-label={label} title={label}>
    {mode === "light" ? <Moon size={18} /> : <Sun size={18} />}
    <span>{mode === "light" ? "Dark mode" : "Light mode"}</span>
  </button>;
}
