import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import App from '@/App'

const config = {
  devLoginEnabled: false,
  localMailCaptureEnabled: false,
  captcha: { enabled: false, provider: 'turnstile', siteKey: null, alwaysRequired: false },
  publicBaseUrl: 'http://localhost:5174',
  messageMaxLength: 1000,
}

const anonymousMe = { authenticated: false, onboarded: false, isAdmin: false, user: null, profile: null }
const token = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ'

type Handler = (url: string, init?: RequestInit) => { status?: number; body: unknown } | undefined
let handler: Handler
const calls: { url: string; init?: RequestInit }[] = []

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } })
}

beforeEach(() => {
  calls.length = 0
  sessionStorage.clear()
  window.history.replaceState(null, '', '/')
  document.cookie = 'XSRF-TOKEN=test-token'
  handler = (url) => {
    if (url.startsWith('/api/config')) return { body: config }
    if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
    if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
    return undefined
  }
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    calls.push({ url, init })
    const result = handler(url, init)
    if (!result) return jsonResponse({ code: 'NOT_FOUND', message: 'Bulunamadı' }, 404)
    return jsonResponse(result.body, result.status ?? 200)
  }))
})

function renderApp(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const route = path.split('#')[0]
  if (path.includes('#')) {
    window.history.replaceState(null, '', path)
  }
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[route]}>
        <Routes>
          <Route path="*" element={<App />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

function bodyOf(url: string) {
  const matching = calls.filter((call) => call.url === url)
  return matching.map((call) => JSON.parse(String(call.init?.body ?? '{}')))
}

describe('E-posta doğrulama', () => {
  it('bağlantıyı açınca tokenı adres çubuğundan kaldırır ve onay verilene kadar doğrulamaz', async () => {
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url === '/api/auth/email-verification/status') return { body: { status: 'VALID', username: 'deniz' } }
      if (url === '/api/auth/email-verification/confirm') return { body: { message: 'E-posta adresin doğrulandı.' } }
      if (url.startsWith('/api/public/usernames/')) return { body: { available: true, reason: null } }
      return undefined
    }
    renderApp(`/eposta-dogrula#token=${token}`)

    expect(await screen.findByRole('heading', { name: 'Hesabını tamamla' })).toBeInTheDocument()
    expect(screen.getByText('Şifreni belirle ve ask kullanmaya başla.')).toBeInTheDocument()
    expect(screen.getByLabelText('Kullanıcı adı')).toHaveValue('deniz')
    expect(screen.getByLabelText('Şifre')).toHaveAttribute('autocomplete', 'new-password')
    expect(screen.getByLabelText('Şifre tekrarı')).toHaveAttribute('autocomplete', 'new-password')
    expect(window.location.hash).toBe('')
    expect(localStorage.getItem('token')).toBeNull()
    expect(bodyOf('/api/auth/email-verification/confirm')).toHaveLength(0)
    expect(bodyOf('/api/auth/email-verification/status')[0]).toEqual({ token })
  })

  it('şifreleri doğrular, kullanıcı adını değiştirir ve başarılı doğrulamadan sonra karşılama ekranına yönlendirir', async () => {
    const user = userEvent.setup()
    let authenticated = false
    const signedIn = {
      authenticated: true,
      onboarded: true,
      isAdmin: false,
      loginRequired: false,
      user: { name: 'yenideniz', email: 'deniz@example.com', pictureUrl: null },
      profile: {
        username: 'yenideniz',
        displayName: 'yenideniz',
        profileUrl: 'http://localhost:5174/yenideniz',
        avatarUrl: null,
        biography: null,
        questionPrompt: 'Bana anonim olarak bir şey sor...',
        anonymousMessagesEnabled: true,
      },
    }
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: authenticated ? signedIn : anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url === '/api/auth/email-verification/status') return { body: { status: 'VALID', username: 'deniz' } }
      if (url === '/api/auth/email-verification/confirm') {
        authenticated = true
        return { body: signedIn }
      }
      if (url.startsWith('/api/public/usernames/')) return { body: { available: true, reason: null } }
      if (url.startsWith('/api/owner/')) return { body: { items: [], content: [], nextCursor: null } }
      return undefined
    }
    renderApp(`/eposta-dogrula#token=${token}`)
    await screen.findByRole('heading', { name: 'Hesabını tamamla' })

    await user.type(screen.getByLabelText('Şifre'), 'guclu-sifre-1')
    await user.type(screen.getByLabelText('Şifre tekrarı'), 'baska-sifre-1')
    await user.click(screen.getByRole('button', { name: 'Hesabımı oluştur' }))
    expect(await screen.findByText('Şifreler eşleşmiyor.')).toBeInTheDocument()
    expect(bodyOf('/api/auth/email-verification/confirm')).toHaveLength(0)

    await user.click(screen.getByRole('button', { name: 'Şifre alanını göster' }))
    expect(screen.getByLabelText('Şifre')).toHaveAttribute('type', 'text')

    await user.clear(screen.getByLabelText('Kullanıcı adı'))
    await user.type(screen.getByLabelText('Kullanıcı adı'), 'yenideniz')
    await user.clear(screen.getByLabelText('Şifre tekrarı'))
    await user.type(screen.getByLabelText('Şifre tekrarı'), 'guclu-sifre-1')
    await user.click(screen.getByRole('button', { name: 'Hesabımı oluştur' }))
    await waitFor(() => expect(bodyOf('/api/auth/email-verification/confirm')).toEqual([{
      token,
      username: 'yenideniz',
      password: 'guclu-sifre-1',
      passwordConfirmation: 'guclu-sifre-1',
    }]))
    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Hesabını tamamla' })).not.toBeInTheDocument())
    expect(screen.queryByRole('heading', { name: "ask'e hoş geldin" })).not.toBeInTheDocument()
  })

  it('otomatik giriş tamamlanamazsa giriş sayfasında açıklama gösterir', async () => {
    const user = userEvent.setup()
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url === '/api/auth/email-verification/status') return { body: { status: 'VALID', username: 'deniz' } }
      if (url === '/api/auth/email-verification/confirm') {
        return { body: { authenticated: false, onboarded: false, loginRequired: true, message: 'Hesabın oluşturuldu. Devam etmek için giriş yap.' } }
      }
      if (url.startsWith('/api/public/usernames/')) return { body: { available: true, reason: null } }
      return undefined
    }
    renderApp(`/eposta-dogrula#token=${token}`)
    await screen.findByRole('heading', { name: 'Hesabını tamamla' })
    await user.type(screen.getByLabelText('Şifre'), 'guclu-sifre-1')
    await user.type(screen.getByLabelText('Şifre tekrarı'), 'guclu-sifre-1')
    await user.click(screen.getByRole('button', { name: 'Hesabımı oluştur' }))
    expect(await screen.findByText('Hesabın oluşturuldu. Devam etmek için giriş yap.')).toBeInTheDocument()
  })

  it('alınmış kullanıcı adı hatasını gösterir ve aynı bağlantıyla yeniden denemeye izin verir', async () => {
    const user = userEvent.setup()
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url === '/api/auth/email-verification/status') return { body: { status: 'VALID', username: 'deniz' } }
      if (url === '/api/auth/email-verification/confirm') {
        return {
          status: 409,
          body: {
            code: 'USERNAME_TAKEN',
            message: 'Bu kullanıcı adı alınmış. Başka bir kullanıcı adı seçebilirsin.',
            fields: { username: 'Bu kullanıcı adı alınmış. Başka bir kullanıcı adı seçebilirsin.' },
          },
        }
      }
      if (url.startsWith('/api/public/usernames/')) return { body: { available: true, reason: null } }
      return undefined
    }
    renderApp(`/eposta-dogrula#token=${token}`)
    await screen.findByRole('heading', { name: 'Hesabını tamamla' })
    await user.type(screen.getByLabelText('Şifre'), 'guclu-sifre-1')
    await user.type(screen.getByLabelText('Şifre tekrarı'), 'guclu-sifre-1')
    await user.click(screen.getByRole('button', { name: 'Hesabımı oluştur' }))
    expect(await screen.findByText('Bu kullanıcı adı alınmış. Başka bir kullanıcı adı seçebilirsin.')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Hesabını tamamla' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Hesabımı oluştur' })).toBeEnabled()
  })

  it.each([
    ['EXPIRED', 'Bu bağlantının süresi dolmuş.'],
    ['CONSUMED', 'Bu bağlantı daha önce kullanılmış veya artık geçerli değil.'],
    ['INVALID', 'Bu bağlantı geçersiz.'],
  ])('%s durumunu gösterir', async (status, message) => {
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url === '/api/auth/email-verification/status') return { body: { status } }
      return undefined
    }
    renderApp(`/eposta-dogrula#token=${token}${status}`)
    expect(await screen.findByText(message)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Doğrulama e-postasını yeniden gönder' })).toBeInTheDocument()
  })

  it('doğrulama bekleniyor sayfasında yeniden gönderimi geri sayımla sınırlar', async () => {
    sessionStorage.setItem('ask.pendingVerificationEmail', 'deniz@example.com')
    renderApp('/eposta-dogrulama-bekleniyor')
    expect(await screen.findByRole('heading', { name: 'E-postanı kontrol et' })).toBeInTheDocument()
    expect(screen.getByText(/deniz@example.com/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Yeniden gönder (60 sn)' })).toBeDisabled()
  })
})

describe('Şifre sıfırlama', () => {
  it('giriş sayfasında Şifremi unuttum bağlantısını gösterir', async () => {
    renderApp('/giris')
    expect(await screen.findByRole('link', { name: 'Şifremi unuttum' })).toHaveAttribute('href', '/sifremi-unuttum')
  })

  it('şifre sıfırlama isteğinde genel yanıtı gösterir', async () => {
    const user = userEvent.setup()
    const message = 'Eğer bu e-posta adresine kayıtlı bir hesap varsa, şifre sıfırlama bağlantısı gönderilecektir.'
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url === '/api/auth/password-reset/request') return { body: { message } }
      return undefined
    }
    renderApp('/sifremi-unuttum')
    await user.type(await screen.findByLabelText('E-posta'), 'yok@example.com')
    await user.click(screen.getByRole('button', { name: 'Sıfırlama bağlantısı gönder' }))
    expect(await screen.findByRole('status')).toHaveTextContent(message)
    expect(bodyOf('/api/auth/password-reset/request')).toEqual([{ email: 'yok@example.com' }])
    expect(screen.getByRole('button', { name: /Tekrar gönder/ })).toBeDisabled()
  })

  it('yeni şifreyi gönderir ve giriş sayfasına yönlendirir', async () => {
    const user = userEvent.setup()
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url === '/api/auth/password-reset/status') return { body: { status: 'VALID' } }
      if (url === '/api/auth/password-reset/confirm') return { body: { message: 'Şifren güncellendi.' } }
      return undefined
    }
    renderApp(`/sifre-sifirla#token=${token}`)
    await screen.findByRole('heading', { name: 'Yeni şifreni belirle' })
    expect(window.location.hash).toBe('')
    await user.type(screen.getByLabelText('Yeni şifre'), 'yeni-sifre-123')
    await user.type(screen.getByLabelText('Yeni şifre tekrarı'), 'yeni-sifre-123')
    await user.click(screen.getByRole('button', { name: 'Şifremi güncelle' }))
    expect(await screen.findByRole('heading', { name: 'Şifren güncellendi' })).toBeInTheDocument()
    expect(bodyOf('/api/auth/password-reset/confirm')[0].token).toBe(token)
    await waitFor(() => expect(screen.getByRole('heading', { name: "ask'e hoş geldin" })).toBeInTheDocument(), { timeout: 5000 })
  })

  it('kullanılmış sıfırlama bağlantısını bildirir', async () => {
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url === '/api/auth/password-reset/status') return { body: { status: 'CONSUMED' } }
      return undefined
    }
    renderApp(`/sifre-sifirla#token=${token}`)
    expect(await screen.findByText('Bu bağlantı daha önce kullanılmış veya artık geçerli değil.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Yeni sıfırlama bağlantısı iste' })).toHaveAttribute('href', '/sifremi-unuttum')
  })
})
