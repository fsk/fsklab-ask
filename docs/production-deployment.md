# Ask üretim dağıtımı

Üretim adresi: `https://ask.fsk.codes`

İstek yolu:

```text
Internet
  -> Sunucudaki Nginx, HTTPS :443
  -> 127.0.0.1:18081
  -> Konteyner içindeki Nginx
  -> Spring Boot backend ve React frontend
  -> PostgreSQL
```

Komutlar çalıştırıldıkları yere göre ayrılmıştır:

1. Yerel MacBook
2. Üretim sunucusu, `root` kullanıcısı
3. Üretim sunucusu, `deploy` kullanıcısı
4. GitHub Actions runner

## GitHub Secrets

| Secret | Kullanım |
| --- | --- |
| `SSH_PRIVATE_KEY` | `deploy` kullanıcısının SSH özel anahtarı |
| `DB_PASSWORD` | PostgreSQL parolası, en az 16 karakter |
| `APP_HMAC_SECRET` | IP özetleri için gizli anahtar, en az 32 karakter ve geliştirme varsayılanı olmamalı |
| `TURNSTILE_SECRET_KEY` | İsteğe bağlı. Yalnızca `CAPTCHA_ENABLED=true` ise zorunlu |
| `R2_ACCESS_KEY_ID` | Cloudflare R2 erişim anahtarı kimliği |
| `R2_SECRET_ACCESS_KEY` | Cloudflare R2 gizli erişim anahtarı |
| `BREVO_API_KEY` | Brevo transactional e-posta API anahtarı. `MAIL_ENABLED=true` iken zorunlu |

## GitHub Variables

| Variable | Beklenen değer |
| --- | --- |
| `SERVER_HOST` | `5.189.182.66` |
| `SERVER_USER` | `deploy` |
| `SERVER_PORT` | `22` |
| `DEPLOY_PATH` | `/opt/fsklab/ask` |
| `PUBLIC_BASE_URL` | `https://ask.fsk.codes` |
| `APP_BIND_ADDRESS` | `127.0.0.1` |
| `APP_PORT` | `18081` |
| `DB_NAME` | `ask` |
| `DB_USERNAME` | `ask_user` |
| `CAPTCHA_ENABLED` | `false` |
| `SSH_KNOWN_HOSTS` | Sunucunun SSH host anahtarı. Altyapı sorumlusu tarafından elle eklenir |
| `STORAGE_TYPE` | `r2` |
| `R2_BUCKET_NAME` | `ask-fsklab` |
| `R2_ACCOUNT_ID` | Cloudflare hesap kimliği |
| `MAIL_ENABLED` | `true` |
| `MAIL_FROM_ADDRESS` | `noreply@fsk.codes` |
| `MAIL_FROM_NAME` | `ask` |

İsteğe bağlı değişkenler:

| Variable | Kullanım |
| --- | --- |
| `ADMIN_EMAILS` | Moderasyon yöneticilerinin e-posta adresleri, virgülle ayrılır |
| `TURNSTILE_SITE_KEY` | Yalnızca `CAPTCHA_ENABLED=true` ise zorunlu |

İş akışı üretimde `DEV_LOGIN_ENABLED=false` ve `COOKIE_SECURE=true` değerlerini kendisi yazar.

## SSH_KNOWN_HOSTS

**Yerel MacBook:**

```bash
ssh-keyscan -p 22 -t ed25519,ecdsa,rsa 5.189.182.66
```

Çıktıdaki anahtar parmak izini, sunucuda daha önce doğrulanmış parmak iziyle karşılaştırın. Doğrulanan satırları GitHub deposunda `SSH_KNOWN_HOSTS` değişkenine kaydedin.

**Üretim sunucusu, root:**

```bash
ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub
```

GitHub Actions, bağlantı sırasında `ssh-keyscan` çalıştırmaz. `SSH_KNOWN_HOSTS` boşsa veya sunucu için kayıt içermiyorsa dağıtım başlamadan durur. SSH bağlantısı `StrictHostKeyChecking=yes` kullanır.

## Rootless Docker

Dağıtım `deploy` kullanıcısının rootless Docker daemon'ını kullanır.

Sunucudaki dağıtım betikleri Docker komutlarından önce şunları ayarlar:

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DOCKER_CONTEXT=rootless
```

Betik şu koşulları doğrular ve biri sağlanmazsa durur:

- Kullanıcı `deploy` ve UID `1001`
- `/run/user/1001/docker.sock` mevcut
- `rootless` Docker context'i mevcut
- Context, `unix:///run/user/1001/docker.sock` adresine bağlı
- Docker daemon erişilebilir
- Docker Compose kullanılabilir
- Docker `rootless` modda çalışıyor

Docker işlemlerinde `sudo` kullanılmaz. `/var/run/docker.sock` kullanılmaz.

**Üretim sunucusu, deploy:**

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DOCKER_CONTEXT=rootless
id
ls -l /run/user/1001/docker.sock
docker context inspect rootless --format '{{.Endpoints.docker.Host}}'
docker info --format '{{json .SecurityOptions}}'
docker compose version
loginctl show-user deploy -p Linger
```

`SecurityOptions` çıktısında `rootless` görünmelidir. `Linger=yes` olmalıdır.

## İlk dağıtım

### 1. Dağıtım dizinini hazırlayın

**Üretim sunucusu, root:**

```bash
install -d -o deploy -g deploy -m 750 /opt/fsklab/ask
ls -ld /opt/fsklab/ask
```

### 2. Host Nginx yapılandırmasını ekleyin

Örnek dosya: `infrastructure/nginx/ask.fsk.codes.conf.example`

**Üretim sunucusu, root:**

Mevcut `ask.fsk.codes` yapılandırmasındaki Certbot tarafından yönetilen sertifika satırlarını koruyun. Örnekteki proxy bölümünü mevcut HTTPS sunucu bloğuna uygulayın.

```bash
nginx -t
systemctl reload nginx
```

Konteynerler 80 veya 443 portunu kullanmaz. Uygulama yalnızca `127.0.0.1:18081` adresinde yayınlanır.

### 3. GitHub ayarlarını kontrol edin

**Yerel MacBook:**

```bash
gh secret list -R fsk/fsklab-ask
gh variable list -R fsk/fsklab-ask
```

### 4. Dağıtımı başlatın

**GitHub Actions runner:**

`master` dalına push yapıldığında veya **Actions > Deploy > Run workflow** ile iş akışı başlar. Önce backend testleri, frontend testleri ve frontend derlemesi çalışır. Testler başarılıysa dağıtım başlar.

Dağıtım sırası:

1. Zorunlu secret ve variable değerleri doğrulanır.
2. Kaynak kod `git archive` ile paketlenir. Ortam dosyaları pakete girmez.
3. Kaynak ve ortam dosyası SSH ile `/opt/fsklab/ask/incoming/<sürüm>` dizinine yüklenir.
4. Sunucuda rootless Docker doğrulanır.
5. Arşiv ve Compose yapılandırması doğrulanır.
6. Yeni imaj `ask-backend:<sürüm>` etiketiyle derlenir. Bu sırada çalışan sürüm değiştirilmez.
7. Yeni sürüm başlatılır ve sağlık kontrolü yapılır.
8. Başarılıysa `/opt/fsklab/ask/current` yeni sürümü gösterir. Önceki sürüm `/opt/fsklab/ask/previous` olarak saklanır.

Sürüm kimliği `<commit SHA>-<run id>-<run attempt>` biçimindedir.

## Dizin düzeni

```text
/opt/fsklab/ask/
  .env                 etkin ortam dosyası, izin 600
  current -> releases/<etkin sürüm>
  previous -> releases/<önceki sürüm>
  releases/<sürüm>/
    .env               sürüme ait ortam dosyası, izin 600
    .image-tag
    .commit
  incoming/<sürüm>/    yükleme sırasında kullanılır, işlem sonunda silinir
```

Compose proje adı `ask` olarak kalır. Kalıcı volume'lar:

| Volume | İçerik |
| --- | --- |
| `ask_ask-postgres` | PostgreSQL verileri |
| `ask_ask-uploads` | Daha önce yerel diske kaydedilmiş profil fotoğrafları ve yerel geliştirme dosyaları |

Dağıtım ve geri dönüş işlemleri volume silmez. `docker compose down -v` kullanılmaz.

## Profil fotoğrafları ve Cloudflare R2

Üretimde yeni profil fotoğrafları özel `ask-fsklab` R2 bucket'ında saklanır. Nesne anahtarı biçimi:

```text
users/{normalizedUsername}/avatar/{uuid}.webp
```

Bucket herkese açık yapılmaz. Görseller uygulama üzerinden `/api/avatars/{profileId}/{imageVersion}` adresinden sunulur. R2 kimlik bilgileri yalnızca backend konteynerine aktarılır.

Uç nokta varsayılan olarak `https://<R2_ACCOUNT_ID>.r2.cloudflarestorage.com` adresidir. Test veya bölgeye özel bucket için `R2_ENDPOINT` ortam değişkeni kullanılabilir.

`STORAGE_TYPE=r2` iken `R2_BUCKET_NAME`, `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID` veya `R2_SECRET_ACCESS_KEY` eksikse uygulama başlamaz. Üretim ortamında `STORAGE_TYPE=r2` zorunludur. Yerel geliştirmede `STORAGE_TYPE=filesystem` kullanılır ve R2 kimlik bilgileri gerekmez.

V5 migration, daha önce `/uploads/avatars/` altında saklanan profil fotoğraflarının referanslarını korur. Bu dosyalar `ask_ask-uploads` volume'undan uygulama uç noktası üzerinden sunulmaya devam eder. Bu nedenle volume korunmalıdır. Kullanıcı fotoğrafını değiştirdiğinde veya kullanıcı adını değiştirdiğinde yeni görsel etkin depolamaya yazılır.

Silinmesi gereken nesneler PostgreSQL `storage_objects` tablosunda izlenir. Başarısız silme işlemleri zamanlanmış görev tarafından yeniden denenir. Etkin bir profil tarafından kullanılan nesne silinmez.

Sunucudaki Nginx yapılandırmasında `client_max_body_size` en az `6m` olmalıdır. 5 MB boyutundaki yüklemeler multipart ek yüküyle birlikte bu sınırın altında kalır.

## E-posta doğrulama ve şifre sıfırlama

Uygulama e-posta doğrulama ve şifre sıfırlama e-postalarının yanında `furkankulaksiz68@gmail.com` adresine günlük gönderim özeti ve kota uyarısı gönderir. Gönderim Brevo Transactional Email REST API üzerinden `POST https://api.brevo.com/v3/smtp/email` isteğiyle yapılır. Gönderen `ask <noreply@fsk.codes>` olur.

`BREVO_API_KEY` yalnızca backend konteynerine çalışma zamanı ortam değişkeni olarak aktarılır. Docker build argümanı olarak kullanılmaz ve frontend paketine eklenmez.

Dağıtım iş akışı `MAIL_ENABLED=true` iken `BREVO_API_KEY`, `MAIL_FROM_ADDRESS` ve `MAIL_FROM_NAME` değerlerinin tanımlı olduğunu denetler. Üretimde uygulama `MAIL_ENABLED=true` ve Brevo API anahtarı olmadan başlamaz. E-posta bağlantıları yalnızca `PUBLIC_BASE_URL` değerinden üretilir; üretimde bu adres `https://ask.fsk.codes` olmalıdır.

Kayıt formu kullanıcı adı ve e-posta adresi ister. Yeni kayıtlar doğrulama tamamlanana kadar `pending_registrations` tablosunda bekler ve `users` tablosundaki e-posta adresini ayırmaz. Bekleyen kayıtta şifre saklanmaz. Doğrulama sayfasında e-posta adresinin sahibi kullanıcı adını kontrol eder, gerekirse değiştirir ve hesabın şifresini kendisi belirler. Böylece başka birinin e-posta adresiyle başlatılmış kaydın şifresi devralınmaz. Hesap ve profil oluşturulduktan sonra kullanıcı otomatik olarak giriş yapar.

V7 migration, bekleyen kayıtlara kullanıcı adı sütunu ekler ve bekleyen kayıtlardaki şifre özetlerini kaldırır. Migration öncesinden kalan bekleyen kayıtlar, doğrulama sırasında kullanıcı adı seçilerek tamamlanabilir.

V6 migration, migration sırasında mevcut ve silinmemiş tüm kullanıcıları doğrulanmış olarak işaretler. Mevcut kullanıcılar ve yöneticiler giriş yapmaya devam eder. Daha önce uygulanmış migration dosyaları değiştirilmez.

Bağlantılardaki token URL parçasında (`#token=...`) taşınır. Tarayıcı bu parçayı sunucuya göndermediği için token erişim kayıtlarına yazılmaz. Sayfa açıldığında parça adres çubuğundan kaldırılır. Doğrulama ve sıfırlama yalnızca açık kullanıcı onayıyla gönderilen POST isteğinde tamamlanır; bağlantının açılması tokenı tüketmez.

### Brevo takip ayarları

Brevo, transactional e-postalardaki bağlantıları tıklama takibi için kendi yönlendirme alanına çevirebilir. API isteğinde bu davranışı kapatan bir parametre bulunmuyor. Brevo topluluğundaki açıklamalara göre transactional tıklama takibinin tamamen kapatılması yalnızca talep üzerine ve Enterprise planlarda sunuluyor.

Dağıtımdan önce Brevo panelinde şu ayarları kontrol edin:

1. Settings > Automations > Transactional emails > Tracking bölümünde Anonymous email tracking seçeneğini etkinleştirin. Bu seçenek takibi alıcıyla ilişkilendirmeyi azaltır, ancak bağlantıların yönlendirme adresine çevrilmesini engellemez.
2. Kimlik doğrulama bağlantılarının yönlendirme üzerinden geçmemesi için Brevo desteğinden transactional e-postalarda tıklama takibinin kapatılmasını isteyin.
3. Gönderici alan adı `fsk.codes` için Brevo'nun istediği SPF ve DKIM kayıtlarının doğrulandığını kontrol edin.
4. İlk gönderimden sonra alınan e-postadaki bağlantının doğrudan `https://ask.fsk.codes/...` adresini gösterdiğini kontrol edin.

Uygulama e-postalara kendi takip pikseli veya takip yönlendirmesi eklemez.

### Günlük kota

Brevo ücretsiz planının günlük sınırı 300 e-postadır. Uygulama PostgreSQL'de UTC gününe göre en fazla 290 gönderim denemesi ayırır. Doğrulama e-postaları bu sınırın en fazla 260 denemesini kullanabilir; kalan 30 deneme şifre sıfırlama için ayrılır. Kota sayacı uygulama yeniden başlatıldığında sıfırlanmaz.

Kota dolduğunda istekler aynı genel yanıtı alır ve e-posta gönderilmez. Kullanıcı kota yenilendikten sonra doğrulama e-postasını yeniden isteyebilir veya şifre sıfırlama bağlantısı isteyebilir.

`furkankulaksiz68@gmail.com` adresine her UTC günü tamamlandıktan sonra önceki günün özeti gönderilir. Özet, doğrulama bağlantısı e-postası alan farklı kişi sayısını, gönderilen doğrulama ve şifre sıfırlama e-postalarını ve toplam gönderim denemesini içerir. Günlük gönderim denemesi 250'ye ulaştığında, yani 300 e-postalık haktan 50 hak kaldığında, aynı adrese o gün için bir kez kota uyarısı gönderilir. Bu bildirimler de günlük kotaya sayılır ve kullanıcı e-postalarının 290 sınırının üzerinde, Brevo'nun 300 sınırına kadar gönderilebilir. Alıcı adresi `MAIL_NOTIFICATION_RECIPIENTS` ile değiştirilebilir. Bildirim alıcısı moderasyon yetkisi vermez.

### Yerel geliştirme

`MAIL_ENABLED=false` iken Brevo'ya istek gönderilmez. Üretim dışındaki ortamlarda iletiler `email_outbox` tablosunda şifreli olarak tutulur ve `GET /api/dev/mail?email=...` uç noktasından okunabilir. Doğrulama bekleniyor ve şifremi unuttum sayfaları bu durumda yerel bağlantıyı gösterir. Üretim ortamında bu uç nokta 404 döner.

## Sağlık doğrulaması

**Üretim sunucusu, deploy:**

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DOCKER_CONTEXT=rootless
cd /opt/fsklab/ask/current

bash infrastructure/deploy/health-check.sh http://127.0.0.1:18081

curl -sS -D - --max-time 10 http://127.0.0.1:18081/actuator/health
curl -fsS --max-time 10 http://127.0.0.1:18081/actuator/health | jq -e '.status == "UP"'

curl -sS -o /dev/null -D - --max-time 10 -H 'Accept: text/html' http://127.0.0.1:18081/
curl -fsS --max-time 10 http://127.0.0.1:18081/api/config | jq -e 'type == "object"'

docker compose -p ask --env-file /opt/fsklab/ask/.env -f docker-compose.yml ps
ss -ltnp | grep 18081
```

Sağlık kontrolü şu koşulların tamamını arar:

- `/actuator/health` HTTP 200 döner.
- Yanıtın `Content-Type` değeri JSON içerir.
- Yanıt geçerli JSON'dur ve `status` alanı `UP` değeridir. Bu durum PostgreSQL bağlantı kontrolünü de kapsar.
- `/api/config` HTTP 200 ve JSON nesnesi döner.
- `/` ve `/giris` HTTP 200 döner. Ana sayfa React uygulamasının HTML içeriğini taşır.

HTML yanıtı backend sağlık kontrolü olarak kabul edilmez. Actuator yalnızca `health` uç noktasını yayınlar ve ayrıntıları göstermez.

**Yerel MacBook:**

```bash
curl -sS -D - --max-time 15 https://ask.fsk.codes/actuator/health
curl -fsS --max-time 15 https://ask.fsk.codes/actuator/health | jq -e '.status == "UP"'
curl -sSI --max-time 15 http://ask.fsk.codes/
curl -fsS --max-time 15 https://ask.fsk.codes/ | grep '<div id="root"></div>'
```

HTTP isteği HTTPS adresine yönlenmelidir.

## Geri dönüş

Dağıtım sağlık kontrolünden geçmezse ve önceki bir sürüm varsa, betik önceki uygulama sürümünü yeniden başlatmayı dener.

Sınırlama: Yeni sürüm Flyway ile veritabanı şemasını değiştirdiyse önceki uygulama sürümü yeni şemayla uyumlu olmayabilir. Migration dosyaları önceki sürümden farklıysa otomatik geri dönüş yapılmaz. PostgreSQL verisi hiçbir durumda otomatik olarak geri alınmaz veya silinmez. Bu durumda önce yedek alın ve şema uyumluluğunu elle inceleyin.

İlk dağıtımda önceki sürüm yoktur. Başarısız ilk dağıtımda backend ve Nginx konteynerleri durdurulur, PostgreSQL volume'u korunur.

**Üretim sunucusu, deploy:** Elle geri dönüş:

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DOCKER_CONTEXT=rootless
readlink -f /opt/fsklab/ask/current
readlink -f /opt/fsklab/ask/previous
DEPLOY_PATH=/opt/fsklab/ask bash /opt/fsklab/ask/current/infrastructure/deploy/rollback.sh
```

Migration dosyaları farklıysa komut onay ister. Onay vermek için:

```bash
CONFIRM_MIGRATION_ROLLBACK=yes DEPLOY_PATH=/opt/fsklab/ask \
  bash /opt/fsklab/ask/current/infrastructure/deploy/rollback.sh
```

## Veritabanı yedeği ve geri yükleme

**Üretim sunucusu, deploy:** Yedek:

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DOCKER_CONTEXT=rootless
umask 077
mkdir -p /opt/fsklab/ask/backups
docker compose -p ask --env-file /opt/fsklab/ask/.env \
  -f /opt/fsklab/ask/current/docker-compose.yml \
  exec -T postgres pg_dump -U ask_user -d ask -Fc \
  > "/opt/fsklab/ask/backups/ask-$(date +%Y%m%d-%H%M%S).dump"
ls -lh /opt/fsklab/ask/backups
```

Profil fotoğrafları:

```bash
docker run --rm \
  -v ask_ask-uploads:/uploads:ro \
  -v /opt/fsklab/ask/backups:/backup \
  alpine:3 tar -czf "/backup/uploads-$(date +%Y%m%d-%H%M%S).tar.gz" -C /uploads .
```

Yedeği yerel bilgisayara kopyalamak için **Yerel MacBook**:

```bash
scp deploy@5.189.182.66:/opt/fsklab/ask/backups/ask-YYYYMMDD-HHMMSS.dump .
```

Geri yükleme mevcut verilerin üzerine yazar. Önce güncel bir yedek alın ve uygulamayı durdurun.

**Üretim sunucusu, deploy:**

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DOCKER_CONTEXT=rootless
cd /opt/fsklab/ask/current
docker compose -p ask --env-file /opt/fsklab/ask/.env -f docker-compose.yml stop backend nginx
docker compose -p ask --env-file /opt/fsklab/ask/.env -f docker-compose.yml \
  exec -T postgres pg_restore -U ask_user -d ask --clean --if-exists \
  < /opt/fsklab/ask/backups/ask-YYYYMMDD-HHMMSS.dump
docker compose -p ask --env-file /opt/fsklab/ask/.env -f docker-compose.yml up -d
bash infrastructure/deploy/health-check.sh http://127.0.0.1:18081
```

## Güvenli veritabanı parolası değiştirme

GitHub'daki `DB_PASSWORD`, mevcut veritabanının kullandığı paroladan farklıysa dağıtım durur. Eski parola sessizce kullanılmaz. Parola otomatik değiştirilmez ve volume silinmez.

Parolayı değiştirmek için:

1. **Üretim sunucusu, deploy:** Yukarıdaki yedekleme komutuyla yedek alın.
2. **Üretim sunucusu, deploy:** PostgreSQL içindeki kullanıcı parolasını değiştirin. Komut parolayı etkileşimli olarak sorar:

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DOCKER_CONTEXT=rootless
docker compose -p ask --env-file /opt/fsklab/ask/.env \
  -f /opt/fsklab/ask/current/docker-compose.yml \
  exec postgres psql -U ask_user -d ask -c '\password ask_user'
```

3. **Üretim sunucusu, deploy:** `/opt/fsklab/ask/.env` ve `/opt/fsklab/ask/current/.env` içindeki `DB_PASSWORD` değerini yeni parolayla güncelleyin. Dosya izinlerini `600` olarak koruyun. Parolayı komut geçmişine yazmayın; dosyayı bir düzenleyiciyle değiştirin.

```bash
chmod 600 /opt/fsklab/ask/.env /opt/fsklab/ask/current/.env
stat -c '%a %n' /opt/fsklab/ask/.env /opt/fsklab/ask/current/.env
```

4. **Yerel MacBook:** GitHub secret değerini aynı yeni parolayla güncelleyin:

```bash
gh secret set DB_PASSWORD -R fsk/fsklab-ask
```

5. **GitHub Actions runner:** Deploy iş akışını yeniden çalıştırın.
6. **Üretim sunucusu, deploy:** Sağlık kontrolünü çalıştırın.

## Sorun giderme

**Üretim sunucusu, deploy:**

```bash
export XDG_RUNTIME_DIR="/run/user/$(id -u)"
export DOCKER_CONTEXT=rootless
cd /opt/fsklab/ask/current

docker compose -p ask --env-file /opt/fsklab/ask/.env -f docker-compose.yml ps
docker compose -p ask --env-file /opt/fsklab/ask/.env -f docker-compose.yml logs --tail=150 backend
docker compose -p ask --env-file /opt/fsklab/ask/.env -f docker-compose.yml logs --tail=100 nginx
docker compose -p ask --env-file /opt/fsklab/ask/.env -f docker-compose.yml logs --tail=100 postgres
docker compose -p ask --env-file /opt/fsklab/ask/.env -f docker-compose.yml \
  exec -T postgres psql -U ask_user -d ask -c 'select version, success from flyway_schema_history order by installed_rank;'
docker volume ls | grep '^ask_'
ls -la /opt/fsklab/ask /opt/fsklab/ask/releases
stat -c '%a %U %n' /opt/fsklab/ask/.env
```

**Üretim sunucusu, root:**

```bash
nginx -t
systemctl status nginx --no-pager
tail -n 100 /var/log/nginx/error.log
ss -ltnp | grep -E ':(80|443|18081)\b'
ufw status
```

**GitHub Actions runner:** İş akışı günlükleri GitHub deposunun **Actions** sekmesinde görülür.

**Yerel MacBook:**

```bash
gh run list -R fsk/fsklab-ask --workflow deploy.yml
gh run view -R fsk/fsklab-ask --log-failed
```

Diğer uygulamaları etkileyebilecek `docker system prune` gibi genel temizlik komutlarını kullanmayın.
