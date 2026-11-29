import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
} from 'react'

const STORAGE_KEY = 'sqlagent-theme'

const ThemeContext = createContext({
  theme: 'light',
  preference: 'system',
  setThemePreference: () => {},
  toggleTheme: () => {},
})

function getSystemTheme() {
  return window.matchMedia?.('(prefers-color-scheme: dark)').matches
    ? 'dark'
    : 'light'
}

function getInitialPreference() {
  const stored = localStorage.getItem(STORAGE_KEY)
  if (stored === 'light' || stored === 'dark' || stored === 'system') {
    return stored
  }
  return 'system'
}

export function ThemeProvider({ children }) {
  const [preference, setPreference] = useState(getInitialPreference)
  const [systemTheme, setSystemTheme] = useState(getSystemTheme)
  const theme = preference === 'system' ? systemTheme : preference

  useEffect(() => {
    const media = window.matchMedia?.('(prefers-color-scheme: dark)')
    if (!media) return undefined
    const handleChange = () => setSystemTheme(media.matches ? 'dark' : 'light')
    media.addEventListener?.('change', handleChange)
    return () => media.removeEventListener?.('change', handleChange)
  }, [])

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme)
    localStorage.setItem(STORAGE_KEY, preference)
  }, [preference, theme])

  const setThemePreference = useCallback((nextPreference) => {
    if (['light', 'dark', 'system'].includes(nextPreference)) {
      setPreference(nextPreference)
    }
  }, [])

  const toggleTheme = useCallback(() => {
    setPreference(theme === 'light' ? 'dark' : 'light')
  }, [theme])

  const value = useMemo(() => ({
    theme,
    preference,
    setThemePreference,
    toggleTheme,
  }), [theme, preference, setThemePreference, toggleTheme])

  return (
    <ThemeContext.Provider value={value}>
      {children}
    </ThemeContext.Provider>
  )
}

export function useTheme() {
  return useContext(ThemeContext)
}
