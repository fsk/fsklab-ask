import { useEffect, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { motion } from 'framer-motion'
import { ArrowRight, EyeOff, MessageCircleHeart, Search, Share2, ShieldCheck } from 'lucide-react'
import { api, queryString } from '@/lib/api'
import type { SearchResult } from '@/lib/types'
import { LoginButton, useMe } from '@/components/common/Auth'
import { UserAvatar } from '@/components/common/Avatar'
import { Input } from '@/components/ui/form'
import { Button } from '@/components/ui/button'

const examples = [
  {
    name: 'Furkan',
    username: 'ornek',
    messages: [
      { author: 'Anonim', text: 'Yazılımcı olmasaydın ne olurdun?' },
      { author: 'Furkan', text: 'Muhtemelen pilot olurdum.', owner: true },
      { author: 'Anonim', text: 'Neden pilot?' },
      { author: 'Furkan', text: 'Çocukluk hayalimdi.', owner: true },
    ],
  },
  {
    name: 'Elif',
    username: 'ornek',
    messages: [
      { author: 'Anonim', text: 'Sıcak, meraklı, cesur.' },
      { author: 'Elif', text: 'Üçü de çok hoş, teşekkür ederim!', owner: true },
    ],
  },
  {
    name: 'Mert',
    username: 'ornek',
    messages: [
      { author: 'Anonim', text: 'Gece yürüyüşleri için bir şarkı: Sezen Aksu – Gülümse.' },
      { author: 'Mert', text: 'Listeye ekledim, harika seçim.', owner: true },
    ],
  },
]

function ProfileSearch() {
  const [query, setQuery] = useState('')
  const [debounced, setDebounced] = useState('')
  const navigate = useNavigate()

  useEffect(() => {
    const timer = setTimeout(() => setDebounced(query.trim()), 250)
    return () => clearTimeout(timer)
  }, [query])

  const { data, isFetching } = useQuery({
    queryKey: ['profile-search', debounced],
    queryFn: () => api.get<SearchResult[]>(`/api/public/profiles/search${queryString({ q: debounced })}`),
    enabled: debounced.replace(/^@/, '').length >= 2,
  })

  const showResults = debounced.replace(/^@/, '').length >= 2

  return (
    <form
      role="search"
      className="relative mx-auto w-full max-w-xl"
      onSubmit={(event) => {
        event.preventDefault()
        const username = query.trim().replace(/^@/, '')
        if (!username) return
        const exact = data?.find((result) => result.username.toLowerCase() === username.toLowerCase())
        if (exact) {
          navigate(`/${exact.username}`)
        } else if (data?.length === 1) {
          navigate(`/${data[0].username}`)
        }
      }}
    >
      <label htmlFor="profile-search" className="sr-only">Profil ara</label>
      <Search className="pointer-events-none absolute left-4 top-1/2 size-5 -translate-y-1/2 text-muted-foreground" aria-hidden />
      <Input
        id="profile-search"
        value={query}
        onChange={(event) => setQuery(event.target.value)}
        placeholder="Kullanıcı adı veya isimle profil ara"
        className="h-14 rounded-full pl-12 pr-28 shadow-sm"
        autoComplete="off"
        enterKeyHint="search"
      />
      <Button type="submit" size="sm" className="absolute right-2 top-1/2 -translate-y-1/2">
        Ara
      </Button>
      {showResults && (
        <div className="absolute inset-x-0 top-full z-20 mt-2 overflow-hidden rounded-3xl border border-border bg-popover text-left shadow-xl">
          {isFetching && !data && <p className="p-4 text-sm text-muted-foreground">Aranıyor…</p>}
          {data && data.length === 0 && <p className="p-4 text-sm text-muted-foreground">Eşleşen profil bulunamadı.</p>}
          <ul>
            {data?.map((result) => (
              <li key={result.username}>
                <Link to={`/${result.username}`} className="flex items-center gap-3 px-4 py-3 transition-colors hover:bg-secondary">
                  <UserAvatar src={result.avatarUrl} name={result.displayName} size="md" />
                  <span className="min-w-0">
                    <span className="block truncate font-semibold">{result.displayName}</span>
                    <span className="block truncate text-sm text-muted-foreground">@{result.username}</span>
                  </span>
                  <ArrowRight className="ml-auto size-4 text-muted-foreground" aria-hidden />
                </Link>
              </li>
            ))}
          </ul>
        </div>
      )}
    </form>
  )
}

export function LandingPage() {
  const { data: me } = useMe()

  return (
    <div className="space-y-20 sm:space-y-28">
      <section className="pt-6 text-center sm:pt-14">
        <motion.p
          initial={{ opacity: 0, y: 8 }}
          animate={{ opacity: 1, y: 0 }}
          className="mx-auto mb-5 inline-flex items-center gap-2 rounded-full border border-border bg-card px-3.5 py-1.5 text-xs font-semibold text-muted-foreground"
        >
          <EyeOff className="size-3.5" aria-hidden /> Anonim soru ve cevap
        </motion.p>
        <motion.h1
          initial={{ opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ delay: 0.05 }}
          className="mx-auto max-w-3xl font-serif text-[2.55rem] font-bold leading-[1.08] tracking-tight sm:text-6xl"
        >
          Sana söyleyemediklerini <span className="text-brand">anonim</span> olarak söylesinler.
        </motion.h1>
        <motion.p
          initial={{ opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ delay: 0.1 }}
          className="mx-auto mt-6 max-w-xl text-lg leading-relaxed text-muted-foreground"
        >
          Profilini oluştur, bağlantını paylaş. Arkadaşların kayıt olmadan sana anonim mesaj göndersin; sen de yanıtlayıp konuşmaları paylaş.
        </motion.p>
        <motion.div
          initial={{ opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ delay: 0.15 }}
          className="mt-8 flex flex-col items-center justify-center gap-3"
        >
          {me?.authenticated ? (
            <Button size="lg" variant="brand" asChild>
              <Link to={me.onboarded ? '/panel' : '/baslangic'}>
                {me.onboarded ? 'Panele git' : 'Profilini tamamla'} <ArrowRight />
              </Link>
            </Button>
          ) : (
            <LoginButton label="Ücretsiz profilini oluştur" className="w-full max-w-xs" />
          )}
        </motion.div>
        <div className="mt-10">
          <ProfileSearch />
        </div>
      </section>

      <section aria-labelledby="examples-title">
        <div className="mb-8 text-center">
          <h2 id="examples-title" className="font-serif text-3xl font-bold tracking-tight">Örnek anonim konuşmalar</h2>
          <p className="mt-2 text-muted-foreground">Konuşmalar böyle görünür. Aşağıdakiler yalnızca örnek tasarımlardır.</p>
        </div>
        <div className="grid gap-4 md:grid-cols-3">
          {examples.map((example, index) => (
            <motion.article
              key={example.name}
              initial={{ opacity: 0, y: 16 }}
              whileInView={{ opacity: 1, y: 0 }}
              viewport={{ once: true, margin: '-40px' }}
              transition={{ delay: index * 0.08 }}
              className="rounded-3xl border border-border bg-card p-5"
            >
              <div className="mb-4 flex items-center gap-2.5">
                <UserAvatar name={example.name} size="sm" />
                <span className="text-sm font-semibold">{example.name}</span>
              </div>
              <div className="space-y-2.5">
                {example.messages.map((message, messageIndex) => (
                  <div key={messageIndex} className={message.owner ? 'flex justify-end' : 'flex justify-start'}>
                    <div
                      className={
                        message.owner
                          ? 'max-w-[88%] rounded-2xl rounded-tr-sm bg-owner px-3.5 py-2.5 text-sm text-owner-foreground'
                          : 'max-w-[88%] rounded-2xl rounded-tl-sm border border-border bg-background px-3.5 py-2.5 text-sm'
                      }
                    >
                      <span className={message.owner ? 'mb-0.5 block text-[11px] font-semibold opacity-70' : 'mb-0.5 block text-[11px] font-semibold text-brand'}>
                        {message.author}
                      </span>
                      {message.text}
                    </div>
                  </div>
                ))}
              </div>
            </motion.article>
          ))}
        </div>
      </section>

      <section aria-labelledby="how-title" className="grid gap-4 sm:grid-cols-3">
        <h2 id="how-title" className="sr-only">Nasıl çalışır</h2>
        {[
          { icon: MessageCircleHeart, title: 'Bağlantını paylaş', text: 'Sana özel bağlantıyı hikâyende veya biyografende paylaş.' },
          { icon: ShieldCheck, title: 'Kontrol sende', text: 'Hangi mesajların yayınlanacağına sen karar verirsin. İstemediğini gizle veya sil.' },
          { icon: Share2, title: 'Güzel kartlarla paylaş', text: 'Soruları ve cevapları Instagram, Threads ve X için hazır görsellere dönüştür.' },
        ].map((item) => (
          <div key={item.title} className="rounded-3xl border border-border bg-card/70 p-6">
            <item.icon className="mb-4 size-6 text-brand" aria-hidden />
            <h3 className="font-semibold">{item.title}</h3>
            <p className="mt-1.5 text-sm leading-relaxed text-muted-foreground">{item.text}</p>
          </div>
        ))}
      </section>
    </div>
  )
}
