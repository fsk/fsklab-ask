import { Link } from 'react-router-dom'
import { Button } from '@/components/ui/button'

export function PrivacyPage() {
  return (
    <article className="prose-ask space-y-5 leading-relaxed">
      <h1 className="font-serif text-3xl font-bold">Gizlilik</h1>
      <p>
        Ask, FSK Lab tarafından geliştirilen bir anonim soru ve cevap deneyidir. Bu sayfa hangi verilerin işlendiğini özetler.
      </p>
      <h2 className="font-serif text-xl font-bold">Profil sahipleri</h2>
      <p>
        Hesap oluşturduğunda e-posta adresin ve adın hesabını oluşturmak için kullanılır. Şifren yalnızca geri döndürülemez bir özet olarak saklanır. E-posta adresin herkese açık profilde gösterilmez. Seçtiğin kullanıcı adı, görünen ad, biyografi ve profil fotoğrafı herkese açıktır.
      </p>
      <h2 className="font-serif text-xl font-bold">Anonim ziyaretçiler</h2>
      <p>
        Anonim mesaj göndermek için kayıt gerekmez. Tarayıcına yalnızca sunucunun okuyabildiği, rastgele bir oturum çerezi yerleştirilir. Sunucu bu çerezin değerini değil, yalnızca geri döndürülemez özetini saklar. Oturum, başlattığın konuşmalara yanıt verebilmen için kullanılır.
      </p>
      <p>
        Anonim oturum bilgileri, IP adresleri ve göndericiye ait özel bilgiler profil sahiplerine veya diğer ziyaretçilere gösterilmez. Gönderdiğin mesajlar profil sahibinin ayarlarına göre herkese açık yayınlanabilir; mesaj içeriğine kimliğini belli edecek bilgiler yazmaktan kaçın.
      </p>
      <h2 className="font-serif text-xl font-bold">Kötüye kullanımın önlenmesi</h2>
      <p>
        Spam ve kötüye kullanımı sınırlamak için istek sıklığı ölçülür. Bu amaçla IP adresleri açık biçimde saklanmaz; gizli bir anahtarla özetlenerek geçici olarak kullanılır.
      </p>
      <h2 className="font-serif text-xl font-bold">Saklama ve silme</h2>
      <p>
        Süresi dolan anonim oturumlar, silinen konuşmalar ve eski istatistik kayıtları yapılandırılan saklama sürelerinin sonunda temizlenir. Hesabını ayarlar sayfasından silebilirsin; profilin ve konuşmaların kaldırılır.
      </p>
    </article>
  )
}

export function TermsPage() {
  return (
    <article className="space-y-5 leading-relaxed">
      <h1 className="font-serif text-3xl font-bold">Kullanım koşulları</h1>
      <p>Ask'i kullanarak aşağıdaki kuralları kabul etmiş olursun.</p>
      <ul className="list-disc space-y-2 pl-5">
        <li>Taciz, tehdit, nefret söylemi, cinsel içerik, spam veya başkalarının kişisel bilgilerini içeren mesajlar gönderme.</li>
        <li>Anonimlik, kötüye kullanım için bir koruma değildir. Kuralları ihlal eden içerikler gizlenebilir veya kaldırılabilir; göndericiler engellenebilir.</li>
        <li>Gönderdiğin anonim mesajlar herkese açık olarak yayınlanabilir.</li>
        <li>Profil sahipleri, profillerinde yayınlanan içerikten ve verdikleri yanıtlardan sorumludur.</li>
        <li>Uygunsuz içerikleri konuşma sayfasındaki bildirim seçeneğiyle bildirebilirsin.</li>
      </ul>
      <p className="text-sm text-muted-foreground">Ask, FSK Lab tarafından yürütülen deneysel bir projedir.</p>
    </article>
  )
}

export function NotFoundPage() {
  return (
    <div className="py-16 text-center">
      <p className="font-serif text-6xl font-bold text-brand">404</p>
      <h1 className="mt-4 font-serif text-3xl font-bold">Sayfa bulunamadı</h1>
      <p className="mt-3 text-muted-foreground">Aradığın sayfa taşınmış veya hiç var olmamış olabilir.</p>
      <Button className="mt-6" asChild><Link to="/">Ana sayfaya dön</Link></Button>
    </div>
  )
}
