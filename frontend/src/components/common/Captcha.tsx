import { useEffect, useRef } from 'react'
import { useConfig } from './Auth'

declare global {
  interface Window {
    turnstile?: {
      render: (element: HTMLElement, options: Record<string, unknown>) => string
      remove: (id: string) => void
      reset: (id: string) => void
    }
  }
}

let scriptPromise: Promise<void> | null = null

function loadScript() {
  if (window.turnstile) return Promise.resolve()
  if (!scriptPromise) {
    scriptPromise = new Promise((resolve, reject) => {
      const script = document.createElement('script')
      script.src = 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit'
      script.async = true
      script.onload = () => resolve()
      script.onerror = () => reject(new Error('Doğrulama yüklenemedi'))
      document.head.appendChild(script)
    })
  }
  return scriptPromise
}

export function Captcha({
  onToken,
  visible,
  resetKey = 0,
}: {
  onToken: (token: string | null) => void
  visible: boolean
  resetKey?: number
}) {
  const { data: config } = useConfig()
  const container = useRef<HTMLDivElement>(null)
  const widgetId = useRef<string | null>(null)
  const enabled = Boolean(config?.captcha.enabled && config.captcha.siteKey && visible)

  useEffect(() => {
    const cannotRender = !enabled || !container.current
    if (cannotRender) return
    let cancelled = false
    loadScript()
      .then(() => {
        const element = container.current
        const turnstile = window.turnstile
        const siteKey = config?.captcha.siteKey
        const unavailable = cancelled || !element || !turnstile || !siteKey
        if (unavailable) return
        if (widgetId.current) {
          turnstile.remove(widgetId.current)
        }
        widgetId.current = turnstile.render(element, {
          sitekey: siteKey,
          language: 'tr',
          theme: document.documentElement.classList.contains('dark') ? 'dark' : 'light',
          callback: (token: string) => onToken(token),
          'expired-callback': () => onToken(null),
          'error-callback': () => onToken(null),
        })
      })
      .catch(() => onToken(null))
    return () => {
      cancelled = true
      if (widgetId.current && window.turnstile) {
        window.turnstile.remove(widgetId.current)
        widgetId.current = null
      }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [enabled, resetKey, config?.captcha.siteKey])

  if (!enabled) return null
  return (
    <div className="space-y-1">
      <p className="text-xs text-muted-foreground">Devam etmek için güvenlik doğrulamasını tamamla.</p>
      <div ref={container} />
    </div>
  )
}
