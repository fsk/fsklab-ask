# Ask

FSK Lab tarafından geliştirilen anonim soru ve cevap platformu.

Üretim adresi: [https://ask.fsk.codes](https://ask.fsk.codes)

Kullanıcılar herkese açık bir profil oluşturur ve `https://ask.fsk.codes/kullaniciadi` biçiminde bir bağlantı alır. Ziyaretçiler kayıt olmadan anonim mesaj gönderir. Profil sahibi mesajları onaylayabilir ve yanıtlayabilir. Mesajı gönderen anonim ziyaretçi, kendi anonim oturumuyla konuşmaya devam edebilir. Diğer ziyaretçiler yayınlanmış konuşmaları yalnızca okuyabilir.

Arayüzün tamamı Türkçedir.

## Proje yapısı

```text
backend/                 Spring Boot 3, Java 21, Maven
  src/main/java/codes/fsk/ask/
    auth/                E-posta ve şifre ile giriş ve geliştirme girişi
    profile/             Profiller, kullanıcı adları, avatarlar
    anonymous/           Anonim oturumlar
    conversation/        Konuşmalar, mesajlar, yetkilendirme
    moderation/          Engelleme, raporlar, küfür filtresi
    notification/        Bildirimler
    analytics/           Profil ve yönetici istatistikleri
    admin/               Moderasyon paneli API'si
    sharing/             Open Graph meta verileri ve görselleri
    security/            Hız sınırı ve CAPTCHA
    retention/           Veri saklama temizliği
  src/main/resources/db/migration/   Flyway migration'ları
  src/test/              Testcontainers ile entegrasyon testleri
frontend/                React, Vite, TypeScript, Tailwind CSS, shadcn/ui
infrastructure/nginx/    Nginx reverse proxy yapılandırması
docker-compose.yml       Üretim ortamı
docker-compose.dev.yml   Yerel geliştirme veritabanı
.env.example             Ortam değişkenleri örneği
```

Uygulama modüler monolit olarak çalışır. Nginx tüm istekleri backend'e iletir. Backend API'yi `/api` altında sunar ve derlenmiş frontend dosyalarını aynı kaynaktan yayınlar.

## Yerel geliştirme

Gereksinimler: Java 21, Maven, Node.js 20 veya üzeri, Docker.

1. Veritabanını başlatın. PostgreSQL yalnızca `127.0.0.1:5433` adresinde yayınlanır.

```bash
docker compose -f docker-compose.dev.yml up -d
```

2. Frontend'i derleyin.

```bash
cd frontend
npm ci
npm run build
```

3. Backend'i geliştirme girişiyle başlatın.

```bash
cd ../backend
APP_ENV=development \
DEV_LOGIN_ENABLED=true \
FRONTEND_DIR=../frontend/dist \
PUBLIC_BASE_URL=http://localhost:8081 \
UPLOAD_DIR=../data/uploads \
DB_URL=jdbc:postgresql://localhost:5433/ask \
DB_USERNAME=ask \
DB_PASSWORD=ask \
mvn spring-boot:run
```

Uygulama [http://localhost:8081](http://localhost:8081) adresinde açılır. Profil sahipleri `/giris` sayfasından e-posta ve şifreyle kayıt olabilir veya giriş yapabilir. Geliştirme girişi açıksa giriş sayfasında **Geliştirme hesabıyla giriş yap** seçeneği de görünür.

Frontend üzerinde sıcak yenilemeyle çalışmak için ayrı bir terminalde:

```bash
cd frontend
npm run dev
```

Vite geliştirme sunucusu [http://localhost:5174](http://localhost:5174) adresinde çalışır ve `/api`, `/uploads` ve `/actuator` isteklerini `http://localhost:8081` adresine yönlendirir. Bu durumda backend'i `PUBLIC_BASE_URL=http://localhost:5174` ile başlatın.

Geliştirme girişi yalnızca `DEV_LOGIN_ENABLED=true` ve `APP_ENV` üretim değeri değilken kullanılabilir. Üretimde geliştirme girişi açıksa uygulama başlamayı reddeder. Docker Compose üretim yapılandırması `DEV_LOGIN_ENABLED` değerini her zaman `false` yapar.

## Üretim dağıtımı

Uygulama, diğer FSK Lab projeleriyle aynı Ubuntu sunucusunda çalışacak şekilde hazırlanmıştır.

```bash
cp .env.example .env
# .env içindeki DB_PASSWORD ve APP_HMAC_SECRET değerlerini doldurun
docker compose up -d --build
docker compose ps
```

Konteyner içindeki Nginx `127.0.0.1:18081` adresinde yayınlanır. Sunucudaki TLS sonlandıran Nginx, `ask.fsk.codes` isteklerini bu adrese yönlendirir. Host Nginx örneği `infrastructure/nginx/ask.fsk.codes.conf.example` dosyasındadır.

Ayrıntılı üretim dağıtımı, rootless Docker, sağlık kontrolü, geri dönüş, yedekleme ve parola değiştirme adımları [docs/production-deployment.md](docs/production-deployment.md) dosyasındadır.

PostgreSQL portu dışarı açılmaz. Veritabanı verileri `ask-postgres`, yüklenen profil fotoğrafları `ask-uploads` volume'unda saklanır.

### GitHub Actions ile dağıtım

`master` dalına yapılan her push, `.github/workflows/deploy.yml` iş akışını çalıştırır. İş akışı önce backend ve frontend testlerini çalıştırır, ardından kaynak kodu SSH ile sunucudaki `/opt/fsklab/ask` dizinine aktarır. Sunucuda `deploy` kullanıcısının rootless Docker ortamında imaj derlenir ve servisler başlatılır. Dağıtım, sağlık kontrolü başarılı olduğunda tamamlanır. İş akışı GitHub'daki **Actions** sekmesinden elle de başlatılabilir.

Depo secrets:

| Secret | Açıklama |
| --- | --- |
| `SSH_PRIVATE_KEY` | Sunucuya bağlanmak için kullanılan özel SSH anahtarı |
| `DB_PASSWORD` | PostgreSQL parolası |
| `APP_HMAC_SECRET` | IP özetleri için en az 32 karakterlik gizli anahtar |
| `TURNSTILE_SECRET_KEY` | Cloudflare Turnstile gizli anahtarı, CAPTCHA kapalıysa boş kalabilir |

Depo variables:

| Variable | Açıklama |
| --- | --- |
| `SERVER_HOST` | Sunucu adresi |
| `SERVER_USER` | SSH kullanıcısı |
| `SERVER_PORT` | SSH portu, `22` |
| `DEPLOY_PATH` | Sunucudaki dağıtım dizini, `/opt/fsklab/ask` |
| `PUBLIC_BASE_URL` | Genel adres, `https://ask.fsk.codes` |
| `APP_BIND_ADDRESS` | Nginx'in bağlanacağı adres, `127.0.0.1` |
| `APP_PORT` | Nginx portu, `18081` |
| `DB_NAME`, `DB_USERNAME` | PostgreSQL veritabanı ve kullanıcı adı: `ask`, `ask_user` |
| `SSH_KNOWN_HOSTS` | Sunucunun doğrulanmış SSH host anahtarı |
| `ADMIN_EMAILS` | Moderasyon yöneticilerinin e-postaları |
| `CAPTCHA_ENABLED`, `TURNSTILE_SITE_KEY` | CAPTCHA ayarları |

Sağlık kontrolleri:

```bash
curl -fsS http://127.0.0.1:18081/actuator/health | jq -e '.status == "UP"'
docker compose ps
```

Üretim başlatılırken şu koşullar denetlenir:

- `DEV_LOGIN_ENABLED=false`
- `COOKIE_SECURE=true`
- `APP_HMAC_SECRET` en az 32 karakter ve varsayılan geliştirme değeri değil
- `PUBLIC_BASE_URL` `https://` ile başlıyor

## Hesap girişi

Profil sahipleri kullanıcı adı ve e-posta adresiyle kayda başlar, şifrelerini e-posta doğrulaması sırasında belirler ve e-posta ve şifreyle giriş yapar. Şifre en az 8 karakter olmalıdır ve BCrypt özeti olarak saklanır. Aynı e-posta adresiyle ikinci bir aktif hesap oluşturulamaz. Anonim mesaj göndermek için hesap gerekmez.

Yeni kayıt formunda yalnızca kullanıcı adı ve e-posta adresi istenir. Yeni kayıtlar e-posta doğrulaması tamamlanana kadar bekler. Doğrulama bağlantısı 24 saat geçerlidir. Kullanıcı bağlantıyı açtıktan sonra kullanıcı adını kontrol edip şifresini belirleyerek hesabını oluşturur. Hesap oluşturulduğunda otomatik olarak giriş yapılır. Şifre sıfırlama işleminden sonra otomatik giriş yapılmaz. Giriş sayfasındaki “Şifremi unuttum” bağlantısı, 15 dakika geçerli bir şifre sıfırlama bağlantısı gönderir. Şifre sıfırlandığında hesabın mevcut oturumları kapatılır.

Yerel geliştirmede `MAIL_ENABLED=false` kullanın. Bu durumda gerçek e-posta gönderilmez; doğrulama ve sıfırlama bağlantıları ilgili sayfalarda yerel geliştirme bağlantısı olarak gösterilir.

## Moderasyon paneli

`ADMIN_EMAILS` değişkenine yönetici hesaplarının e-posta adreslerini virgülle ayırarak yazın. Bu hesaplar giriş yaptıktan sonra `/moderasyon` sayfasından toplu istatistikleri ve raporları görebilir. Yönetici olmayan kullanıcılar bu sayfaya ve `/api/admin/**` uçlarına erişemez.

## Ortam değişkenleri

| Değişken | Açıklama |
| --- | --- |
| `APP_ENV` | `production` veya `development` |
| `PUBLIC_BASE_URL` | Genel adres, üretimde `https://ask.fsk.codes` |
| `APP_BIND_ADDRESS` | Nginx'in bağlanacağı adres, varsayılan `127.0.0.1` |
| `APP_PORT` | Nginx portu, varsayılan `18081` |
| `COOKIE_SECURE` | Üretimde `true` |
| `APP_HMAC_SECRET` | IP özetleri için en az 32 karakterlik gizli anahtar |
| `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL bağlantı bilgileri. Üretimde veritabanı `ask`, kullanıcı `ask_user` |
| `DB_URL` | Yerel backend için JDBC adresi |
| `ADMIN_EMAILS` | Moderasyon yöneticilerinin e-postaları |
| `DEV_LOGIN_ENABLED` | Yalnızca yerel geliştirme girişi |
| `ANONYMOUS_SESSION_TTL_DAYS` | Anonim oturumun kayan geçerlilik süresi |
| `ANONYMOUS_SESSION_MAX_LIFETIME_DAYS` | Anonim oturumun azami ömrü |
| `RETENTION_ENABLED` | Saklama temizliğini açar |
| `RETENTION_DELETED_CONVERSATION_DAYS` | Silinen konuşmaların kalıcı olarak kaldırılma süresi |
| `RETENTION_PROFILE_VIEW_DAYS` | Profil görüntülenme kayıtlarının saklama süresi |
| `RETENTION_NOTIFICATION_DAYS` | Bildirimlerin saklama süresi |
| `RETENTION_RESOLVED_REPORT_DAYS` | Sonuçlanan raporların saklama süresi |
| `MESSAGE_MAX_LENGTH` | Mesaj uzunluğu sınırı |
| `RATE_LIMIT_ENABLED` | Hız sınırını açar |
| `RATE_LIMIT_MESSAGES_PER_SESSION_HOUR` | Anonim oturum başına saatlik mesaj sınırı |
| `RATE_LIMIT_MESSAGES_PER_IP_HOUR` | IP başına saatlik mesaj sınırı |
| `PROFANITY_FILTER_ENABLED` | Türkçe küfür filtresini açar |
| `PROFANITY_ACTION` | `HOLD` mesajı onaya düşürür, `REJECT` reddeder |
| `EXTRA_PROFANITY_WORDS` | Filtreye eklenecek sözcükler, virgülle ayrılır |
| `CAPTCHA_ENABLED` | Cloudflare Turnstile doğrulamasını açar |
| `CAPTCHA_ALWAYS_REQUIRED` | Her anonim gönderimde CAPTCHA ister |
| `CAPTCHA_SUSPICIOUS_THRESHOLD` | Şüpheli etkinlik sonrası CAPTCHA eşiği |
| `TURNSTILE_SITE_KEY`, `TURNSTILE_SECRET_KEY` | Cloudflare Turnstile anahtarları |
| `MAIL_ENABLED` | Brevo üzerinden gerçek e-posta gönderimini açar. Üretimde `true`, yerel geliştirmede `false` |
| `BREVO_API_KEY` | Brevo API anahtarı. Yalnızca backend tarafından kullanılır |
| `MAIL_FROM_ADDRESS` | Gönderen adresi, `noreply@fsk.codes` |
| `MAIL_FROM_NAME` | Gönderen adı, `ask` |

Küfür listesi `backend/src/main/resources/moderation/profanity-tr.txt` dosyasındadır.

## Testler

Backend entegrasyon testleri Testcontainers ile geçici bir PostgreSQL başlatır. Docker'ın çalışıyor olması gerekir.

```bash
cd backend
mvn test
```

Frontend testleri:

```bash
cd frontend
npm test
npm run build
```

## Paylaşım

Paylaşım kartları tarayıcıda PNG olarak oluşturulur. Desteklenen boyutlar Instagram Hikâye ve WhatsApp Durum için 1080×1920, Instagram Gönderi ve Threads için 1080×1350, X için 1600×900'dür. Temalar: Minimal Light, Midnight Dark, Pastel Gradient, Retro ve Newspaper.

Dosya paylaşımını destekleyen tarayıcılarda Web Share API kullanılır. Desteklenmiyorsa PNG indirilir. Instagram ve Threads, web sayfasından doğrudan gönderi paylaşımına izin vermediği için arayüz indirme adımlarını açıklar. Herkese açık profil ve yayınlanmış konuşma bağlantıları dinamik Open Graph etiketleri ve önizleme görselleri içerir.

## Güvenlik notları

- Anonim oturum belirteci `HttpOnly`, `SameSite=Lax` çerezinde tutulur ve veritabanında yalnızca SHA-256 özeti saklanır.
- Profil sahipleri ve ziyaretçiler anonim oturum kimliğini veya IP adresini göremez.
- Durum değiştiren istekler CSRF belirteci ister.
- Mesajlar düz metin olarak gösterilir.
- Uygulama günlükleri özel mesaj içeriğini ve ham kimlik doğrulama belirteçlerini kaydetmez.
