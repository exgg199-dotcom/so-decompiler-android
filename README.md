# SO Decompiler (Android + Docker Worker)

Android üzerinden `.so` veya `.apk` dosyalarındaki yerel kütüphaneleri incelemek ve **Ghidra 11.1.2** + **angr** kullanarak C/H koduna dönüştürmek için hazırlanmış istemci–sunucu uygulaması.

Arka plan worker mimarisi [dev-rvk/so_decompiler](https://github.com/dev-rvk/so_decompiler) projesindeki konteynerleştirilmiş **Ghidra headless (`CppExporter`) + `angr`** akışından esinlenmiştir. Ghidra (JDK 21 + Linux/x64) ve `angr` Android APK içine doğrudan gömülemediği için Docker tabanlı bir FastAPI worker olarak çalışır; Android uygulaması yalnızca hafif ve hızlı bir istemcidir.

## Özellikler

### Backend (`backend/`)
- **Çoklu motor:** `Ghidra`, `angr`, `both` (ikisi birden) ve anlık `elf_only` modu.
- **Zengin ELF analizi (`pyelftools`):** Mimari, bit, endian, entry point, SONAME, stripped durumu, Build ID, SHA-256, güvenlik bayrakları (PIE, NX, RELRO, Stack Canary), `DT_NEEDED` bağımlılıkları, bölümler (sections), export/import sembolleri ve ASCII stringler.
- **Fonksiyon indeksi:** Hem Ghidra (`Decompiler.java`) hem `angr` çıktılarındaki fonksiyonları adres, boyut ve satır numarasıyla indeksler.
- **Güvenli ve izole çalışma:**
  - `angr` ayrı bir alt süreçte (`worker/angr_runner.py`) çalışır; zaman aşımı veya iptal durumunda süreç temizce sonlandırılır ve bellek serbest bırakılır.
  - Dosya adları temizlenir, yalnızca izinli artifact adları (`out_ghidra.c`, `out_ghidra.h`, `out_angr.c`, `log.txt`, `metadata.json`) sunulur.
  - Büyük `.c` dosyaları için satır bazlı sayfalama (`/lines`) ve sunucu tarafı arama (`/search`).
  - İsteğe bağlı `X-API-Key` koruması (`API_KEY` ortam değişkeni) ve yükleme boyutu sınırı (`MAX_UPLOAD_MB`).

### Android Uygulaması (`android/`)
- **Kotlin + Jetpack Compose + Material 3** (koyu geliştirici teması).
- **Gereksiz izin yok:** `MANAGE_EXTERNAL_STORAGE` istemez; yalnızca `INTERNET` izni ve Android Storage Access Framework (SAF) kullanır.
- **APK içi `.so` seçici:** `.apk` seçildiğinde içindeki tüm `lib/*/*.so` dosyalarını ABI (`arm64-v8a`, `armeabi-v7a`, vb.) ve boyuta göre listeler, aratır ve seçileni çıkarıp gönderir.
- **5 sekmeli detay ekranı:**
  1. **Özet:** ELF başlıkları, güvenlik bayrakları, bağımlılıklar, bölümler ve üretilen dosyaları indirme.
  2. **Fonksiyonlar:** Ghidra / angr / ELF Export listesi, dahili fonksiyon filtresi, arama ve tıklandığında ilgili satıra atlama.
  3. **Kod:** `out_ghidra.c`, `out_ghidra.h`, `out_angr.c` geçişi, satır numaraları, hafif C sözdizimi renklendirmesi, sunucu tarafı arama, sayfalama, kopyala ve SAF ile kaydet.
  4. **Sembol/Metin:** Export, Import ve String listeleri (aranabilir).
  5. **Log:** Canlı worker çıktısı ve kopyalama.

---

## Hızlı Başlangıç — Seçenek 1: GitHub Actions Modu (Sunucusuz / Ücretsiz / PC Gerektirmez)

Bilgisayarın veya VPS'in yoksa uygulama varsayılan olarak **GitHub Actions Modu** ile çalışır:
- Önceden derlenmiş Ghidra 11.1.2 + `angr` worker imajı `ghcr.io/exgg199-dotcom/so-decompiler-worker:latest` adresinde barındırılır.
- İşler ayrı bir **private** worker deposunda (örn. `exgg199-dotcom/so-decompiler-jobs`) GitHub'ın **4 vCPU / 16 GB RAM** runner'larında çalışır (private repoda ayda 2.000 dakika ücretsiz).

### Kurulum (Telefondan)
1. GitHub'da **Settings → Developer settings → Personal access tokens → Fine-grained tokens → Generate new token** yolunu izle.
2. **Repository access:** `Only select repositories` → yalnızca `so-decompiler-jobs` deposunu seç.
3. **Permissions → Repository permissions:**
   - **Contents:** `Read and write`
   - **Actions:** `Read and write`
4. Token'ı oluştur ve kopyala.
5. Android uygulamasında sağ üstten **Ayarlar** → **GitHub Actions** sekmesini seç, depo adını (`exgg199-dotcom/so-decompiler-jobs`) ve Token'ı yapıştır, **Bağlantıyı Test Et** → **Kaydet**.

## Hızlı Başlangıç — Seçenek 2: Kendi Docker Sunucun (PC / VPS)

Bilgisayarında veya VPS'inde Docker kuruluysa:

```bash
# İsteğe bağlı olarak API anahtarı belirleyebilirsin:
# export API_KEY="guclu-bir-anahtar"
docker compose up --build -d
```

İlk build, JDK 21 + Ghidra 11.1.2 + `angr` indirdiği için birkaç dakika sürer. Hazır olduğunda test et:

```bash
curl http://localhost:8000/api/health
```

> **Not:** Sunucuyu yerel ağ dışına açacaksan önüne mutlaka HTTPS (örn. Caddy/Nginx reverse proxy) koy ve `API_KEY` belirle. Android uygulaması yerel ağda (`http://192.168.x.x:8000`) kolay test için `usesCleartextTraffic="true"` ile derlenmiştir.

## Android APK Kullanımı

1. GitHub **Actions → Android Build** (veya **Releases**) altından `SO-Decompiler-debug.apk` dosyasını indirip kur.
2. Sağ üstten **Ayarlar**'a gir ve sunucu adresini yaz (örn. `http://192.168.1.10:8000`, Android Emülatör için `http://10.0.2.2:8000`).
3. **Bağlantıyı Test Et** ile doğrula, kaydet.
4. Bir `.so` veya `.apk` seç, motoru (`Ghidra`, `angr`, `İkisi`, `Sadece ELF`) belirle ve **Decompile Et**'e bas.

## Temel API Uçları

| Yöntem | Yol | Açıklama |
|---|---|---|
| `GET` | `/api/health` | Sunucu durumu ve aktif motorlar |
| `POST` | `/api/jobs` | `.so` yükler (`file`, `tool`, `timeout`, `angr_max_functions`) |
| `GET` | `/api/jobs` | Tüm işleri listeler |
| `GET` | `/api/jobs/{id}` | İş durumu, artifact listesi ve canlı log kuyruğu |
| `POST` | `/api/jobs/{id}/cancel` | Aktif/kuyruktaki işi iptal eder |
| `DELETE` | `/api/jobs/{id}` | Tamamlanmış işi ve dosyalarını siler |
| `GET` | `/api/jobs/{id}/metadata` | ELF metadata + fonksiyon indeksleri (`metadata.json`) |
| `GET` | `/api/jobs/{id}/artifact/{name}` | Dosyayı indirir |
| `GET` | `/api/jobs/{id}/artifact/{name}/lines` | Satır aralığı okur (`start`, `count`) |
| `GET` | `/api/jobs/{id}/artifact/{name}/search` | Sunucu tarafı arama (`q`, `limit`) |

## Teşekkür / Referans

- [dev-rvk/so_decompiler](https://github.com/dev-rvk/so_decompiler) — Ghidra & angr konteynerleştirilmiş `.so` decompiler referans akışı.
- [Ghidra](https://github.com/NationalSecurityAgency/ghidra) (`Decompiler.java`, Apache-2.0 lisansı altındadır).
- [angr](https://github.com/angr/angr).
