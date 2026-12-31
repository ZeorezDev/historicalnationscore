# Sürüm geçmişi

## Yayınlanmamış
- **Tarımcılık (Agraryanizm), Tarımsal İdeolojiler ve Çiftlik Parseli Sistemi Genişlemesi:**
  - **Yeni Ulusal ve Siyasi Parti İdeolojisi — Tarımcılık (`AGRARIANISM` / *Tarımcılık (Agraryanizm)*):** Zeytin yeşili (`#5D7A32`) renk ve Wikimedia Commons kaynaklı lisans doğrulamalı buğday demeti arması (`historical/agrarianism.png` CC0 1.0, `neutral/agrarianism.png` CC BY 3.0; `IDEOLOGY_ASSET_CREDITS.md` ve 10 yuvalı `ideologies.png`) ile `IdeologyRegistry`, siyasi parti kurulumu, HOI4 destek grafiği, anayasa reformları ve `NationalModifierEngine`'e tam entegre edildi. Tarımcılık tüm çiftlik türlerinde yüksek mahsul büyümesi (`+%30`), hasat verimi (`+%25`), birleşik hayvancılık (`+%30`), NPC çiftçi verimliliği (`+%25`), üreme süresi (`-%20`), yakıt/altyapı/sulama/ihracat avantajı sunarken ağır sanayi (`-%10`), askerî sanayi (`-%10`) ve ağır sanayi inşaat maliyeti (`+%10`) ile dengelendi.
  - **Tüm 10 İdeoloji İçin Yapılandırılabilir Tarımsal Profiller ve 10×4 İşletme Matrisi (`historical_nations-agriculture.toml`):** 12 yeni işlevsel tarım ve ağır/askerî sanayi etki kategorisi (toplam 31 kategori), 16. politika alanı (`AGRICULTURAL_POLICY` — 10 ideoloji odaklı tarım politikası) ve mevcut `FARM` arsaları/3B `FARM` quarter'ları üzerinde `PRIVATE_FARM` (Özel Çiftlik), `MUNICIPAL_FARM` (Belediye Çiftliği), `STATE_FARM` (Devlet Çiftliği) ve `COLLECTIVE_FARM` (Kolektif Çiftlik) sınıflandırmaları eklendi. Komünizm kamu ve kolektif çiftliklerde güçlü büyük ölçekli üretim (`+%35` büyüme/verim, `+%30` NPC, `+%20` makine, `-%15` tarım altyapı, `-%10` yakıt, `+%20` belediye gıda deposu kapasitesi) alırken özel çiftlikler yalnızca kendi özel çarpanlarını alır; ideoloji değişikliği asla özel mülke el koymaz.
  - **Mevcut `PropertyBook.effectiveParcel` Entegrasyonu ve Çoklu Parsel Tarım İşletmeleri:** İkinci bir claim/plot sistemi oluşturulmadan mevcut `FARM` plot ve 3B `FARM` quarter'ları kullanıldı; vahşi bölge, tarım dışı plotlar ve `FARM` plot içindeki tarım dışı 3B quarter'lar kesinlikle tarım bonusu almaz. `FarmEnterprise` (sabit UUID, rol ve 9 izin, gönüllü kooperatif daveti, mevcut NPC vatandaş UUID ataması, fiziksel depo bağlantısı, gerçek hazine fonlu altyapı/sulama yükseltmeleri ve günlük bakım/sübvansiyon) ile bitişik birden çok `FARM` parseli birleştirilmeden/silinmeden tek işletme altında yönetilebilir.
  - **Gerçek Oynanış Kancaları, Çift Sayım Önleme ve Eşlikçi Mod Entegrasyonu:** Tek yetkili hasat verimi noktası (`CropHarvestYieldMixin` öncelik `1100`, olgunluk/Silk Touch/oyuncu yerleştirmesi/aynı-tick tekilleştirme ve deterministik kesirli biriktirici ile kopyalama koruması), hayvancılık kancaları (üreme süresi, civciv/yumurta, yün, süt), **Historical Nations Seasons (`HnsClimateBridge`)** canlı iklim ve don/sera entegrasyonu (`Base × Climate × National × Infra`; don=0 kuralı), **Villager Workers** (`WorkerFarming`), **Create 6.0.8** (`HarvesterGuard`/`PloughGuard`/`KineticEfficiencyMixin`) ve **Historical Nations Arsenal / Immersive Vehicles** (`MtsAgriculturalEngineMixin`/`MtsAgriculturalEffectorMixin`) uyumluluğu sıfır döngüsel bağımlılıkla ve opsiyonel mod yokluğunda tam kararlılıkla eklendi (`COMPATIBILITY.md`).
  - **HOI4 Tarzı Çiftlik Yönetimi Arayüzü, Ulusal Tarım Sekmesi ve Türkçe/İngilizce Yerelleştirme:** 10 bölümlü `FarmManagementScreen` (Genel Bakış, Aktif Çarpanlar, 14 günlük üretim çubuk grafiği, HNS mahsul uygunluk çubukları ve tüm 9 yönetim bölümü), `PoliticalOverviewScreen`'de **Tarım (`Agriculture`)** ekonomi özeti sekmesi ve yönetici tarım dengeleme kontrolleri, `/farm` ve `/hnc admin agriculture` komutları ile tam EN/TR yerelleştirme (`1.909` anahtar) eklendi.
- **Kapsamlı İdeoloji, Hükümet, Anayasa ve Siyasi Sistem Yenilemesi:** Mevcut 9 ideoloji (`Liberalism`, `Conservatism`, `Social Democracy`, `Socialism`, `Communism`, `Fascism`, `Monarchism`, `Nationalism`, `Non-Aligned`) veri odaklı JSON şeması (`IdeologyRegistry`), 19 kategorili sunucu yetkili **Ulusal Etki Motoru** (`NationalModifierEngine`) ve dış eşlikçi modlar için `api.NationalModifierApi` ile işlevsel oynanış sistemlerine dönüştürüldü. Tüm gerçek etkiler ticaret tarifeleri (`TradeBook`/`ShopService`), günlük maliye (`DailyFinance`), claim inşaat maliyeti (`GoldCosts`), blok kırma/ekin büyüme (`NationalGameplayHooks`), mülkiyet izolasyonlu fabrika verimliliği (`IndustryStats` + isteğe bağlı Create `KineticEfficiencyMixin`), nüfus/göç/tarım (`PopulationData`/`PopulationService`), askerî seferberlik ve bakım (`Manpower`/`MilitaryService`), diplomasi (`WorldRegistry`/`WarService`) ve reform süresiyle entegre edildi; henüz HNC içinde bulunmayan araştırma ağacı etkisi dürüstçe `[API]` (`EXTERNAL_API_ONLY`) olarak işaretlendi.
- **Yetkili Seçim Politikası Çözümleyici, 15 Ulusal Politika ve Demokratik Korumalar:** `ElectionPolicyResolver` (`MANDATORY` / `OPTIONAL` / `DISABLED`) eklendi. Demokratik hükümetlerde zorunlu seçimler kapatılamaz ve görev süresi sınırsız uzatılamaz; Faşist tek parti varsayılanında rekabetçi kamu seçimleri kapalıdır (sunucu yöneticisi denetim kayıtlı geçersiz kılma yapabilir). `LawEffectEngine` ve `GovernmentAuthority` genişletilerek 15 beyaz listeli ulusal politika alanı (`NationalPolicyCatalog`), parlamenter geçiş onayları, HNC Tarihsel Takvim tabanlı geçici hükümet (caretaker) ve reform bekleme süreleri, aktif seçim ertelemesi (`DEFERRED_ELECTION`) ve sıfır veri kayıplı v0→v2 kayıt geçişi (`PoliticsMigration`) eklendi.
- **Ulusal İstikrar, Hükümet Meşruiyeti ve HOI4 İdeolojik Destek Dağılımı:** Gerçek oynanış koşullarından hesaplanan 0–100 İstikrar ve Meşruiyet göstergeleri, %100.0 toplamlı HOI4 dairesel pasta grafiği (`PoliticalMetricsEngine` — gerçek oyuncu verisi ile simüle NPC nüfusunu şeffaf biçimde ayırır, 7 tarihsel günlük gönüllü vatandaş tercih bekleme süresiyle manipülasyona dirençlidir) ve Dünya Kroniği (`ChronicleService`) siyasi olay kayıtları eklendi.
- **Grand-Strategy İdeoloji Seçim ve Ulusal Siyaset Arayüzleri + Wikimedia Commons İkonografisi:** Wikimedia Commons üzerinden tek tek lisans doğrulaması yapılmış SVG kaynaklardan yerel olarak oluşturulan 128×128 Tarihsel ve Yapılandırılabilir Nötr İkon Paketi (`IDEOLOGY_ASSET_CREDITS.md`), yeniden tasarlanmış `IdeologySelectionScreen` (arama, dosya, uyumlu hükümet/seçim çubuğu ve etki karşılaştırmalı onay penceresi) ve 4 sekmeli `PoliticalOverviewScreen` (`Genel Bakış`, `Politikalar`, `Tarihçe`, `Yönetim`) tam İngilizce ve Türkçe yerelleştirmeyle (`1.667` anahtar) eklendi. `/nation createwith <ideoloji> <hükümet> <ad>`, `/politics overview|ideology|policies|preference|policy` ve `/hnc admin ideology ...` komutları eklendi.
- **Hapishane:** Başkan bir şehir plotunu `/plot set type jail` ile hapishane yapar; durduğu nokta hücre olur. Başkan veya yardımcısı `/town jail <oyuncu> <dakika> [sebep]` ile hapse atar, `/town unjail` ile çıkarır. Mahkûm hapishane plotundan çıkamaz, komut kullanamaz, blok kıramaz veya koyamaz, eşya ve panel işlemi yapamaz; yalnızca sohbete yazabilir. Ceza yeniden girişte ve sunucu yeniden başlatıldığında sürer. Ceza süresi oyuncu çevrimdışıyken de işler; `[justice]` bölümündeki `offlineTimeCounts = false` ile yalnızca oyunda geçen süre sayılır.
- **Outlaw:** `/town outlaw add|remove <oyuncu>` ve `/town outlaw list`. Listedeki oyuncu şehir sınırına giremez, oraya ışınlanamaz ve davet edilemez. Aktif savaşta karşı taraftaysa yasak uygulanmaz.
- Araç kullanırken **U** ile Immersive Vehicles panelini açmak artık "Bağımsız beylik sistemi devre dışıdır" uyarısı vermez. Recruits aynı tuşu beylik ekranı için kullanıyor; ekran kapalı kalmaya devam eder.
- Şehir claim sınırı artık şehir gelişim seviyesine göre belirlenir (`[claims.levelLimits]`): **Yerleşim (Sv. 1):** 16, **Köy (Sv. 2):** 64, **Kasaba (Sv. 3):** 256, **Şehir (Sv. 4):** 768, **Metropol (Sv. 5):** 5000 chunk. Tekli claim, haritadan toplu claim ve savaş ilhakı şehrin kendi seviye sınırını uygular; seviye düşürülürse mevcut araziler korunur ancak sınırın üzerine yeni claim alınamaz. HNC varsayılan olarak (`grantTownClaimCapacityInOpac = true`) belediye başkanının OPAC claim kapasitesini kasabanın seviye sınırı kadar otomatik genişletir, böylece Şehir/Metropol kasabaları OPAC'ın 500 chunk kişisel sınırına takılmaz (kişisel OPAC claim'leri yine OPAC'ın kendi sınırında kalır).
- **Haritadan toplu claim:** Belediye başkanı siyasi haritanın üst çubuğunda **Çoklu Seçim** modunu açar, boş chunk'lara sağ tıklayarak veya sağ tuşla sürükleyerek çoklu seçim yapar. **CLAIM AL** toplam altını gösterip onay ister; onaydan sonra altın envanterden alınır. Bir chunk bile alınamazsa hiçbir chunk alınmaz ve altın eksilmez. Ağ protokolü değiştiği için sunucu ve istemciler birlikte güncellenmelidir.
- **Admin onaylı fabrikalar:** Sanayi arsasındaki Create makineleri, admin fabrikayı onaylayana kadar güç almaz. Oyuncu `/factory request` ile onay ister; admin `/hnc admin industry requests|visit|approve|reject` ile inceler. Onayda güç kendiliğinden gelir, redde veya onay geri alınınca kesilir. Sonradan eklenen arsalar ayrıca onaylanır.
- **Dikkat:** Güncellemeden önce kurulmuş fabrikalar da onaysız başlar. Eski davranış için `requireAdminApproval = false`.
- Satılan veya ilhak edilen arsadaki eski fabrika kaydı artık yeni sahibin fabrika kurmasını engellemez.
- `api.NationInfoRegistry` eklendi: eşlikçi modlar `/n info` bilgisine (ulus paneli ve sohbet) salt okunur satırlar ekleyebilir. Historical Nations Arsenal bunu ulusun donanmasını gemi türüne göre listelemek için kullanıyor.

## 14.2.1 — National & Municipal Flags

- Added independent, UUID-bound Town and Nation flags, server-checked editing, rectangular transparent previews and on-demand image synchronization.
- Added flags to dossiers, directories, map cards, government and military screens, and Towny border titles.

## 13.2.0 — Political Identity & Party Visual Overhaul

- **Özel Siyasi Parti Logosu Yükleme (Sürükle & Bırak ve Yerel Dosya Seçici):** Mevcut `Politics` parti kayıt sistemini bozmadan parti liderlerinin bilgisayarlarından özel parti logosu yüklemesi eklendi. **Yöntem A (Sürükle & Bırak):** Windows Dosya Gezgini'nden doğrudan `POLITICAL PARTY CUSTOMIZATION` ekranına sürükle-bırak (`Screen.onFilesDrop`). **Yöntem B (Yerel Dosya Seçici):** Minecraft render iş parçacığını dondurmadan arka planda çalışan çapraz platform `TinyFileDialogs` (Windows STA yedekli) `Browse Files` / `Dosya Seç` penceresi.
- **Güvenli Görsel Doğrulama, Kırpma Düzenleyici ve 256×256 RGBA Normalleştirme (`PartyLogoImageProcessor`):** Uzantıya güvenmek yerine dosya bayt imzası (magic bytes) ve tam piksel açılımından önce `ImageReader` başlık boyutu denetimiyle decompression bomb, hareketli GIF/APNG, çalıştırılabilir dosya (`MZ`/`ELF`/`PK`), SVG/XML betiği, >2 MB ve >2048×2048 görseller reddedilir. Yükleme öncesi dama tahtası saydamlık zemininde yakınlaştırma/uzaklaştırma, kaydırma, `Square Crop` / `Fit Image` ve sıfırlama kontrolleri en-boy oranını korur, şeffaflığı (alpha) bozmaz, tüm EXIF/meta verileri temizler ve oyuncu tasarımını parti rengiyle boyamaz.
- **Sunucu Taraflı Kalıcı Depolama, Çok Oyunculu Parçalı Senkronizasyon ve GPU Dinamik Doku Önbelleği (`PartyLogoStorage`, `PartyBrandingNetwork`, `ClientPartyLogoCache`):** Doğrulanmış logolar `<world>/data/historical_nations/party_logos/<sha256>.png` altında atomik olarak saklanır; yeniden başlatma, lider devri, parti isim değişikliği ve seçimlerde korunur. Oturum kimlikli, zaman aşımlı, hız sınırlı (30 sn bekleme süreli) ve SHA-256 doğrulamalı 16 KB parçalı ağ transferi ile tüm oyunculara isteğe bağlı indirilir; LRU sınırlandırmalı `DynamicTexture` önbelleği eski revizyonları ve sunucudan çıkışta GPU dokularını sızıntısız temizler.
- **Kısıtlamasız 16.7 Milyon RGB / HEX Parti Rengi ve 9 İdeoloji Görsel Yenilemesi (`PartyColorUtil`):** İdeolojiden ve devlet/şehir harita sınır renklerinden tamamen bağımsız `#000000`–`#FFFFFF` (`#RRGGBB`) renk seçimi, etkileşimli HSV (Ton + Doygunluk/Parlaklık) seçici, doğrulamalı HEX girişi, RGB önizleme, 12 tarihsel renk paleti ve WCAG kontrast yardımcıları eklendi. Mevcut 9 ideolojinin tamamına özel 32×32 madalyon ikon atlası (`ideologies.png`), başlık ve tarafsız tarihsel açıklama kartları eklendi.
- **Fiziksel Seçim Pusulası, Parlamento, Hükümet, Harita ve Dünya Kroniği Entegrasyonu:** Fiziksel Oy Kabini pusulasında (`BallotPaperScreen`) her parti sütununda yüklenen özel parti logosu, `#RRGGBB` başlık şeridi, parti adı/kısaltması, aday cilt portresi ve mevcut `EVET` mührü animasyonu/sesi korunarak gösterilir; oylama açıldığında parti logosu ve rengi seçim kaydına kilitlenir. Parlamento yarım daire sandalye grafiği (`ParliamentScreen`) partilerin tam `#RRGGBB` renklerini kullanır (canlı `YES`/`NO`/`ABSTAIN` oylama renkleri korunur); parti profilleri (`PartyProfileScreen`), koalisyon/kabine ekranları, `/n info`, Siyasi Dünya Haritası bilgi kartları ve olay anındaki tarihsel parti kimliğini saklayan Dünya Kroniği (`WorldChronicleScreen`) entegre edildi.
- **Komutlar, Yönetici Moderasyonu ve Yapılandırma:** `/party`, `/party customize`, `/party logo`, `/party logo remove`, `/party color <hex>`, `/party info [parti]` ve denetim günlükleriyle (`/hnc admin partylogo status|list|inspect|remove|restore|purge|audit`) yönetici moderasyon araçları, `[politicalCustomization]` sunucu ayarları ve tam EN/TR yerelleştirme eklendi.

## 13.1.0 — Historical Calendar & World Chronicle Update

- **Sunucu Yetkili Tarihsel Dünya Saati (`HistoricalCalendar`):** **1 Ocak 1936, 12:00** başlangıçlı, varsayılan olarak **1 gerçek gün = 7 tarihsel gün** (`Hız 3 = 1.0x`) hızında akan, 5 hız kademeli (`0.25x`, `0.5x`, `1.0x`, `2.0x`, `4.0x`) ve `PAUSED` durumlu sunucu saati eklendi. Monoton `System.nanoTime()` + tam sayı rasyonel biriktirme ile TPS bağımsız ve sıfır kayan nokta sapmalıdır; Minecraft gündüz/gece döngüsünden ve mevcut seçim/savaş/vergi/maaş sürelerinden tamamen bağımsızdır. Varsayılan olarak sunucu kapalıyken duraklar (`advanceWhileOffline = false`), yeniden başlatmalarda asla 1936'ya sıfırlanmaz ve gelecek yıllar sınırsızdır.
- **Orijinal Hearts of Iron IV Tarih HUD'ı (`Hoi4DateHud`):** Hearts of Iron IV `topbar.gui` `time_control_window` düzenini ve yerel HOI4 kurulumundan kayıpsız dönüştürülen orijinal dokuları (`date_pause_button_bg.png`, `date_pause_button.png`, `speed_step.png`, `zoom_out.png`, `zoom_in.png`) kullanarak sağ üstte kalıcı `12:00, 1 Jan, 1936` tarih göstergesi eklendi. Durum etkileri, BossBar ve v13.0.1 Towny bildirimleriyle çakışmaz; `/calendar togglehud` ile kişiselleştirilebilir.
- **Dünya Kroniği ve Otomatik Tarih Arşivi (`ChronicleBook`, `ChronicleService`, `WorldChronicleScreen`):** Şehir, devlet, isim değişikliği, başkent, ittifak, savaş, barış antlaşması, seçim, parlamento, koalisyon, gensoru, anayasa, yasa, referandum, ambargo, ulusal para birimi, fabrika ve şehir değerlendirme olaylarını idempotent olarak ve olay anındaki tarihsel isim anlık görüntüleriyle kaydeder. Eski v13.0.1 dünyaları ilk açılışta otomatik olarak temel harita ve `Established before 1 January 1936` etiketiyle geçirilir. Gizli oy pusulaları asla açığa çıkarılmaz; gerçek dünya İkinci Dünya Savaşı senaryosu tetiklenmez.
- **HOI4 Dünya Haberleri Penceresi (`Hoi4EventScreen`) ve `/n info` / `/t info` Tarihçe Sekmesi:** Büyük küresel olaylarda varsayılan olarak oynanışı kesmeyen bildirim şeridi ve `[N]` tuşuyla/kronikten açılabilen orijinal `event_news_bg.png` gazete penceresi eklendi. `/n info` ve `/t info` panellerine kuruluş tarihi, yaş, önceki isimler, liderlik geçmişi ve ilgili kronik olaylarını gösteren `History` görünümü eklendi; dağılmış devlet ve şehirler arşivden incelenebilir.
- **Tarihsel Siyasi Dünya Haritası (`PoliticalMapScreen` — `HISTORICAL` Modu):** Mevcut 1:500 Dünya haritası, kalibrasyon ve arazi döşemeleri yeniden kullanılarak artımlı sınır değişiklik kaydı (`TerritorialChange`) ve periyodik sıkıştırılmış kontrol noktaları (`MapStateSnapshot`) ile geçmiş herhangi bir tarihteki salt okunur sınırlar yeniden oluşturulur. Başlangıç tarihinden önceki tarihler için `NO HISTORICAL DATA` bildirimi gösterilir; salt okunur görünümde claim/ışınlanma/değişiklik yapılamaz.
- **Komutlar ve Yönetim:** `/date`, `/calendar`, `/calendar togglehud`, `/chronicle`, `/history`, `/history nation <devlet>`, `/history town <şehir>`, `/calendar admin pause|resume|speed|advance|set|status|announce`, `/hnc admin calendar`, `/chronicle admin export` (JSON & CSV dışa aktarımı) ve tam EN/TR yerelleştirme eklendi.

## 13.0.1 — Towny Territory & Border Notifications Update

- Orijinal Towny eklentisinin (`ChunkNotification`, `TitleNotification`, `ChunkNotificationUtil`) bölge, sınır, parsel ve vahşi bölge bildirim davranışı yerel vanilla Minecraft paketleriyle (`ClientboundSetTitleTextPacket`, `ClientboundSetSubtitleTextPacket`, `ClientboundSetTitlesAnimationPacket`, `ClientboundSetActionBarTextPacket`) bağımsız Forge 1.20.1 uygulaması olarak (`TerritoryNotifier`) eklendi.
- **Şehir Sınır Başlıkları (Title/Subtitle):** Şehir UUID geçişlerinde (Vahşi Bölge → Şehir, Şehir A → Şehir B, Şehir → Vahşi Bölge, ışınlanma ve `/t spawn` / `/n spawn`) başlık ve alt başlık gösterilir; aynı şehir içinde chunk değiştirirken tekrarlanmaz. Tüm Towny yer tutucuları (`{townname}`, `{town_motd}`, `{town_residents}`, `{town_residents_online}`, `{nationname}`, `{nationcapital}`, `{nation_motd}`, `{nation_residents}`, `{nation_residents_online}`, `{wilderness}`) gerçek HNC verilerine bağlandı; başkentler için `Capital City of %n` / `%s Başkenti` desteği eklendi.
- **Klasik Towny Eylem Çubuğu, Parsel ve 3B Quarter Bildirimleri:** Orijinal Towny renk şeması (`&6 ~ `, `&7 - `, `&2`, `&6`, `&a`, `&b[Home]`, `&e[For Sale by %s: %s]`, `&e[Not For Sale]`, `&6[%s]`, `&f[%s]`), özel parsel adı önceliği, `[Residential]` gösterim ayarı (Hearts of Steel için varsayılan açık; `strictTownyMode` ile birebir Towny uyumluluğu), gerçek satış para birimi biçimlendirmesi, parsel grupları, isteğe bağlı `[Occupied]` etiketi ve aynı chunk içinde dikey kat geçişlerini algılayan 3B Quarter desteği eklendi. Eski `ParcelProtection.entry` dinleyicisi birleştirilerek çift bildirim engellendi.
- **Kişisel Bildirim Tercihleri (`/res toggle`):** `/res toggle townborder`, `/res toggle ignoreplots`, `/res toggle ignorequarters` (ve `/resident` takma adı) ile kalıcı oyuncu tercihleri eklendi. `ACTION_BAR`, `CHAT`, `BOSSBAR` (savaş BossBar'larına dokunmadan) ve `NONE` modları, yapılandırılabilir süre ve 1 saniyelik yenileme zamanlayıcısı desteklenir.
- Kişisel OPaC claim'leri yanlışlıkla HNC şehri olarak gösterilmez; tüm oyuncu kaynaklı isimlerde biçimlendirme kodu (`§`/`&`) enjeksiyonu temizlenir; İngilizce ve Türkçe yerelleştirme eklendi.

## 13.0.0 — Parliament, Constitution & Legislative System Update

- Mevcut `Politics`, `PhysicalBallots`, `BallotCheckpoint` ve `BallotPaperScreen` altyapısını genişleterek kalıcı Ulusal Parlamento, Anayasa, Koalisyon Hükümeti, Bakanlıklar, Yasama ve Fiziksel Referandum sistemi eklendi. Eski v12.x devletleri zorla dönüştürülmez; isteğe bağlı anayasal kurulum destekler.
- **Hükümet Türü Entegrasyonu:** `PRESIDENTIAL_REPUBLIC` (doğrudan seçilen başkan gensoruyla düşürülemez; başkanlık vetosu ve 2/3 geçersiz kılma), `PARLIAMENTARY_REPUBLIC` (güvenoyu, koalisyonlar, gensoru), `CONSTITUTIONAL_MONARCHY` (hükümdar korunur, başbakan ve kabine parlamentoya bağlıdır), `ABSOLUTE_MONARCHY` ve `MILITARY_GOVERNMENT` (isteğe bağlı danışma konseyi), `ONE_PARTY_STATE` (tek parti meclisi).
- **Gerçek Oyuncu Temsili ve D'Hondt Sandalye Dağılımı (`DHondtAllocator`):** Tam sayı çapraz çarpım aritmetiğiyle sıfır kayan nokta sapması, yapılandırılabilir seçim barajı (`%0–%25`), bağımsız adaylara en fazla 1 sandalye sınırı, çoklu sandalye engeli, eksik aday listelerinde boş sandalye bırakma (NPC yok) ve fiziksel Oy Kabini + EVET Mührü + Oy Sandığı zorunluluğu eklendi.
- **Koalisyonlar, Güvenoyu, Gensoru ve Merkezi Bakanlık Yetki Çözümleyici (`GovernmentAuthority`):** `PRIME_MINISTER`, `FOREIGN_AFFAIRS`, `FINANCE`, `DEFENCE`, `INTERIOR`, `INDUSTRY`, `TRADE` bakanlıkları gerçek ve sınırlı oyun yetkileriyle `TradeBook`, `WarService`, `Travel`, `WorldRegistry` ve `FactoryRegistry` (yalnızca `STATE` fabrikaları) sistemlerine bağlandı. Para basma, OPaC atlama veya özel mülk/fabrika el koyma yetkisi kesinlikle verilmez; görevden alma anında yetkiler sıfırlanır.
- **Güvenli Yasa Etki Motoru (`LawEffectEngine`) ve Öncelikli Yürürlükten Kaldırma:** Yalnızca beyaz listeli, doğrulanmış yasa etkileri (`SET_IMPORT_TAX`, `ADD_EMBARGO`, `REMOVE_EMBARGO`, `AUTHORIZE_PUBLIC_EXPENDITURE`, `INDUSTRIAL_SUBSIDY`, `SET_CITIZENSHIP_POLICY`, `SET_NATION_SPAWN_PRICE`, `SET_NATION_SPAWN_ACCESS`, `UPDATE_ELECTION_RULES`, `APPROVE_WAR_DECLARATION`, `APPROVE_ALLIANCE`, `APPROVE_PEACE_TREATY`, `AMEND_CONSTITUTION`, `REPEAL_LAW`, `NONE_ROLEPLAY`) desteklenir. İdempotent yürütme, başarısız uygulamada `IMPLEMENTATION_FAILED` kaydı ve önceki yasanın kaldırılmasında en güncel aktif yasadan yeniden hesaplama (precedence-safe repeal) eklendi.
- **Fiziksel Ulusal Referandumlar:** Mevcut Oy Kabini → `EVET`/`HAYIR` kâğıt pusula + EVET mührü animasyonu/sesi → Mühürlü Pusula → Oy Sandığı ve `BallotCheckpoint` çökme kurtarma hattına entegre edildi; komutla referandum oyu engellenir ve 0 oyla referandum geçmez.
- **8 Sekmeli `NATIONAL PARLIAMENT` Arayüzü, Önbellekli Yarım Daire Sandalye Grafiği ve Canlı Oylama Ekranı (`ParliamentScreen`):** `Genel Bakış`, `Vekiller`, `Partiler`, `Hükümet`, `Yasama`, `Anayasa`, `Referandum`, `Tarihçe` sekmeleri, `PlayerFaceRenderer` cilt portreli sandalye ipuçları, canlı YES/NO/ABSTAIN oylama renklendirmesi, gizli oylama maskelemesi, `/n info` özet alanları ve Siyasi Dünya Haritasında `[PARLAMENTOYU GÖR]` entegrasyonu eklendi.
- `/parliament`, `/bill`, `/law`, `/government`, `/constitution`, `/referendum` ve tam denetim günlüklerine sahip `/hnc admin politics` komutları ile `historical_nations-politics.toml` v13.0.0 ayarları eklendi.

## 12.7.0 — National Industry Statistics & Industrial Map Update

- Olay tabanlı Create makine indeksi (`CreateMachineTracker`), canlı makine durumları (`OPERATIONAL`, `IDLE`, `NO_POWER`, `OVERSTRESSED`, `BLOCKED`, `PERMISSION_DENIED`, `UNLOADED`, `UNKNOWN`) ve kinetik ağ kimliğine göre tekilleştirilmiş Stress Unit (Kapasite / Kullanım / Maks. RPM) takibi eklendi. Chunk zorla yükleme veya tam dünya taraması yapılmaz.
- Create 6.0.8 üretim çıkış noktalarına bağlı sunucu taraflı doğrulanmış üretim kaydı eklendi: Mechanical Press (kayış ve dünya içi), Mechanical Mixer & Basin Compacting, Crushing Wheels, Millstone, Mechanical Crafter, Mechanical Saw (karton paket açma hariç), Bulk Fan Processing (Yıkama/Tütsüleme/Ergitme/Lanetleme), Spout Filling, Deployer Belt ve Sequenced Assembly nihai çıktısı (ara aşama eşyaları ve boş kayış döngüleri sayılmaz).
- Şehir ve Devlet Sanayi panellerine gerçek 7 günlük üretim grafikleri, sektör/kasaba dağılım çubukları (`Veri Yok` boş durum göstergesiyle), Nation & Town rehberlerine 7 yeni sanayi sıralama ölçütü ve azalan getirili şeffaf `Industrial Power` sıralaması eklendi.
- Siyasi Dünya Haritasına **Sanayi & Altyapı (`INDUSTRY & INFRASTRUCTURE`)** modu eklendi: 3 aşamalı yakınlaştırma kümelemesi (Devlet → Kasaba → Fabrika), yarı saydam **Sanayi Arsası** katmanı, 5 durum rengi ve lejantı, sektör etiketli fabrika simgeleri ve sağ tık **Fabrika Bilgi Kartı** (`FABRİKAYI GÖR`, `ROTA İŞARETLE`).
- Admin Şehir Değerlendirme ekranına yalnızca bilgilendirici (puan/yıldız/seviye değiştirmeyen) sanayi telemetrisi ve `/hnc admin industry` teşhis/denetim komutları (`suspend`, `resume`, `repair`, `rescan`, `audit`) eklendi.

## 12.6.0 — Factory Ownership & Employment Update

- Mevcut Plot ve 3D Quarter UUID'lerine bağlanan kalıcı Fabrika Kayıt Sistemi (`FactoryRegistry`) eklendi. Çoklu parsel/quarter desteği sunar, yeni claim sistemi oluşturmaz ve kuruluşta altın ücreti almaz.
- İdeolojiden bağımsız `PRIVATE` (Özel), `MUNICIPAL` (Belediye) ve `STATE` (Devlet) mülkiyet türleri, 12 sanayi sektörü, 5 çalışan rolü (`MANAGER`, `ENGINEER`, `WORKER`, `WAREHOUSE_WORKER`, `ACCOUNTANT`), 8 ayrıntılı izin ve onaylı davet akışı (`/factory staff ...`) eklendi. Çalışan çıkarma işlemi bağımsız `/plot trust` kayıtlarını silmez.
- İsteğe bağlı ve varsayılan olarak kapalı (`enableAutomaticSalaries = false`) ulusal para birimli maaş sistemi (`/factory salary offer|accept|cancel`), çift ödeme koruması ve ödeme geçmişi eklendi.
- 5 sekmeli **SANAYİ YÖNETİMİ** arayüzü (`Genel Bakış`, `Çalışanlar`, `Makineler`, `Üretim`, `Ayarlar`), `/factory` komut ağacı, isteğe bağlı Oyuncu Dükkânı–Fabrika bağlantısı (`/factory shop link|unlink`) ve arsa devri / savaş işgali / ilhak / fabrika silme durumlarında fiziksel blokları koruyan güvenli yaşam döngüsü doğrulaması eklendi.

## 12.5.0 — Create Industrial Integration Update

- Minecraft Forge 1.20.1 için **Create 6.0.8** (`com.simibubi.create:create-1.20.1:6.0.8-289:slim`) ile isteğe bağlı (`mandatory=false`) uyumluluk katmanı ve `CreateMixinPlugin` eklendi. Mod, Create kurulu değilken de `NoClassDefFoundError` veya mixin hatası vermeden tam kararlılıkla çalışır.
- Mevcut `/plot set industrial` ve 3D Quarter (`INDUSTRIAL`, `FARM`) sistemi yeniden kullanıldı. Datapack blok etiketleri (`industrial_machines`, `agricultural_machines`, `domestic_mechanisms`) ve config üzerinden hem yerleştirme hem de çalışma anında durdurma (runtime halting) politikaları eklendi.
- Kalıcı makine sahiplik meta verisi (`HncIndustry`) ve dinamik yetki yeniden doğrulaması ile tam Create + OPaC + HNC koruması eklendi: Drill, Saw + TreeCutter sınır koruması, Deployer & Schematic Printer, Harvester/Plough/Roller, Schematicannon fırlatma ve iniş kontrolü, Contraption kurulum/hareket/söküm sınır koruması, Belt/Funnel/Chute/Mechanical Arm/PSI/Frogport/Fluid Pipe/OpenEndedPipe/Hose Pulley sınır koruması, Create yapılandırma paket doğrulaması, Oyuncu Dükkânı çekme engeli + yetkili stok besleme ve temel Create Tren uyumluluğu.

## 12.4.0 - Geographical Settlement & Real World Cities

- Town kuruluşu, sunucudaki konum ve GeoNames kuruluş alanına göre önizleme ve onay gerektirir.
- Kalıcı GeoNames ID bağlantıları, aynı adlı yerleşimler, tarihsel isim yılları ve eski town kayıtları için admin eşleştirmesi eklendi.
- Siyasi harita için bölgesel yerleşim sorguları, şehir araması, kuruluş çemberi, waypoint ve admin merkez düzenleme ekranı eklendi.
- Veri seti kurulum aracı ve indeks regresyon testleri eklendi.

## 12.3.0 - Oyuncu Dükkânları

- Ticaret arsalarına oyuncuların kurabildiği sandık dükkânları eklendi. Dükkânlar eşya alabilir veya satabilir.
- Dükkân sahibi fiyatı, paket miktarını, ödeme para birimini ve personel izinlerini ayarlayabilir. İşlem geçmişi `/qs history` ile görülebilir.

## 12.2.0 - International Spawn & Travel

- Belediye ve ulusal spawn noktaları için ayrı ziyaretçi izinleri ve para birimine bağlı ücretler eklendi.
- Ücretli seyahat teklifleri sunucuda tekrar doğrulanır. Gelir şehir bankasına veya devlet hazinesine aktarılır.
- Siyasi harita ve yönetim paneli ziyaretçi erişimini gösterir. Savaş, işgal, çatışma ve tehlikeli hedef denetimleri tüm seyahat yollarında uygulanır.

## 12.1.0 - Realistic Voting & Ballot Box

- Normal oyuncu oyunu yalnızca fiziksel sandığa teslim ederek kaydeder. Ulusal, yerel ve parti içi seçimler mevcut seçmen listesi ve sayım mekanizmasını kullanır.
- Blockbench ile modellikleri hazırlanan ceviz masa, kilitli sandık ve katlanmış pusula eklendi. Kâğıt pusula aday portreleri, parti sütunları ve sesli EVET mührü içerir.
- Bekleyen oy tercihi sunucuda kalır. Yeniden düzenlenen pusula eski kimliği geçersizleştirir. Sandık teslimi ve sandığın yerel toplamı aynı kurtarma kaydına yazılır.
- Sandık sesi ve dokular proje için üretildi. Sağlanan örnek ses yerel test paketinde kullanılabilir.

## 12.0.0 - Ideology, Political Parties & Elections

- Dokuz ideoloji, altı yönetim biçimi, ülkeye bağlı siyasi partiler ve sunucu saatine göre seçim takvimi eklendi.
- Ulusal seçim sonucu HNC yürütme yetkisini devreder. Anayasal monarşide hükümdar ve hükümet başkanı ayrı tutulur. İsteğe bağlı belediye seçimlerinde mevcut arazi devir kuralları uygulanır.
- Gizli oy, seçmen listesi, ikinci tur, seçim geçmişi, idari denetim, haleflik ve onaylı reform işlemleri eklendi.
- Yönetim paneli ve siyasi harita seçim bilgilerini gösterir. Eski dünyalarda siyasi yapılandırma isteğe bağlıdır.
- Oy onayından önce ayrı bir disk kaydı oluşturulur. Yeniden başlatmada yalnızca eşleşen seçim kimliğinin kaydı uygulanır.

## 11.0.0 — Flag War & Territorial Conquest Update

- Devletler arası resmî savaş ilanı (`/war declare <devlet>`), varsayılan **24 saatlik** hazırlık süresi (`preparationHours`), **48 saatlik** savaş sonrası ateşkes (`truceHours`), karşılıklı ittifaklar (`/nation ally <devlet>`, `/nation unally <devlet>`) ve müttefiklerin savaşa katılımı (`/war join <devlet>`) eklendi.
- Zamanlanmış savaş saatleri (`[war.schedule]`: varsayılan `Europe/Istanbul` Cumartesi ve Pazar `18:00–23:00`) ve çevrimdışı savunma koruması + kasıtlı çıkışa karşı yapılandırılabilir tolerans süresi (`defenderLogoutGraceSeconds = 300`) eklendi. Savaş penceresi dışında yeni bayrak dikilemez ve aktif sayaçlar otomatik duraklatılır.
- Nodes tarzı **War Capture Flag** çit ele geçirme sistemi eklendi: düşman sınır chunk'ına `minecraft:oak_fence` (veya yapılandırılan çit blokları) yerleştirildiğinde 3 bloklu savaş bayrağına (`çit + 10 aşamalı ilerleme yünü + meşale`) dönüşür, yakındaki oyunculara BossBar geri sayımı gösterilir ve `300` saniye sonunda chunk **OCCUPIED** (işgal) durumuna geçer.
- Doğrudan gökyüzü erişimi, bina/quarter içi ve su altı engeli, bayrak çevresi inşaat/kova yasağı (`flagNoBuildRadius`), savunan oyuncunun veya patlamaların (TNT / Historical Artillery) eşya çoğaltmadan bayrağı imha etmesi ve şehir binaları ile sandıkların OPaC korumasının korunması sağlandı.
- Cephe hattı ilerleme sistemi (`WarFrontier`) eklendi: yalnızca kendi sınırına, işgal edilen cepheye veya en fazla `3` sahipsiz wilderness chunk uzağındaki dış düşman sınırına saldırılabilir; iç bölgelere chunk atlama engellenir.
- Çift taraflı sürüm kilitli **Peace Treaty GUI** (`/war peace <devlet>`) ve **iki aşamalı geri alınabilir (transactional) OPaC ilhak servisi** (`TownTerritories.annexChunksTransactionally`) eklendi. İlhak sırasında altın ücreti alınmaz; mevcut Plot, 3D Quarter ve v10.0.0 Şehir Gelişim Seviyesi / Yıldız değerlendirmeleri korunur. Herhangi bir OPaC hatasında tüm kısmi işlemler atomik olarak geri alınır.
- `/hnc` yönetim paneline **Savaş ve Diplomasi (`WAR & DIPLOMACY`)** sekmesi, **Political World Map**'e **WAR MAP MODE** (`/war map`), diyagonal işgal tarama deseni, kesikli işgal sınırları, tıklanabilir aktif saldırı bayrağı simgeleri ve işgal altındaki kasaba sağ-tık bilgileri eklendi.
- Dünya haritası kamera sınır kilidi (`lockCameraToBounds`), oyun içi `2:1` dikdörtgen Dünya sınırı koruyucusu (`WorldBoundsEnforcer`) ve OP sağ-tık harita ışınlanma kartı eklendi.

## 10.0.0 — Urban Development & City Evaluation

- OP 4 yöneticileri `/hnc admin cities` veya siyasi haritadaki şehir kartından değerlendirme açabilir. Rehber şehir, devlet, seviye ve yıldız filtrelerini, tarihe ve puana göre sıralamayı destekler.
- Mimari (30), ulaşım (20), konut (20), kamu hizmetleri (20) ve tamamlanmışlık (10) puanları elle girilir. Önerilen yıldızı değiştirmek için gerekçe gerekir. Yönetici gelişim seviyesini ayrıca seçer.
- Oyuncular şehir dosyasında kategori puanlarını, değerlendirme tarihini ve herkese açık özeti görür. Özel notlar ve sürümlü geçmiş yöneticilere açıktır. Eşzamanlı düzenlemelerde eski kopyanın kaydı reddedilir.
- Harita, şehir isimlerini gelişim seviyesine ve yakınlaştırmaya göre gösterir. Bir değerlendirmede yalnızca ilgili şehir için güncelleme gönderilir.
- v9 şehirleri ilk değerlendirmelerine kadar Yerleşim seviyesinde ve yıldızsız görünür. Kayıtlar kalıcı şehir kimliğine bağlıdır. Sunucu ve istemci modunu birlikte v10 sürümüne güncelleyin.

## 9.0.0 · Interactive Political World Map Update

- Tam ekran etkileşimli **Political World Map** (`M` tuşu ve `/map` komutu) eklendi. 1930–1950 stratejik harita estetiğiyle 6 bağımsız katman (Terrain, Political, Nation Borders, Town Borders, Settlement Labels, Player Location) desteklenir.
- Çok seviyeli (`z0`..`z7`, `1`..`128` blok/piksel) Anvil `.mca` arazi tile piramidi ve sunucu tick döngüsünden bağımsız arka plan/CLI harita hazırlama aracı (`AnvilTileGenerator` / `/map admin render`) eklendi. Harita açmak veya gezmek asla dünya chunk'larını zorla yüklemez; oyuncular ilk girişten itibaren tüm coğrafyayı inceleyebilir.
- 1:500 MOTFE Dünya haritası (`73.728 × 36.864` blok, `-36864..36863` X, `-18432..18431` Z, `204.8` blok/derece equirectangular) için `calibration.json` ve `[earthMap]` kalibrasyon desteği eklendi.
- Yalnızca OPAC üzerinden doğrulanmış gerçek şehir chunk'ları boyanır; sahipsiz ara bölgeler ve kişisel OPAC claim'leri siyasi sınırlara dahil edilmez. Aynı devlete bağlı bitişik kasabalar arasında devlet sınırı çizilmez, yalnızca ince belediye sınırı gösterilir.
- Kalıcı devlet harita renkleri, `/nation color <#RRGGBB>`, `/nation setcapital <kasaba>`, `/town rename <ad>` ve `/nation rename <ad>` komutları ile sürüm numaralı sıkıştırılmış snapshot + canlı delta senkronizasyonu (`MapNetwork` / `PoliticalMapServer`) eklendi.
- Claim edilmiş kasaba toprağına sağ tıklayınca açılan **Town Bilgi Kutucuğu** (`VIEW TOWN` ve tıklanabilir devlet başlığı), harita arama çubuğu (kasaba, devlet ve `X Z` koordinat arama) ve v8.0.0 yönetim ekranlarıyla çift yönlü `Haritada Göster` (`VIEW ON MAP`) entegrasyonu eklendi.
- Sunucu kimliğine (`MapId`) göre yalıtılmış GPU (`DynamicTexture` LRU) ve disk tile önbelleği (`ClientTileCache`) ile `64×64` chunk uzamsal indeksleme (`ClientMapState`) eklendi.
- `/town spawn`, `/town set spawn` (`/town setspawn`), `/nation spawn` ve `/nation set spawn` (`/nation setspawn`) komutları ile yönetim GUI (`OfficeActions`) kısayolları eklendi; spawn noktaları OPAC kasaba/devlet arazisi doğrulamasıyla kalıcı olarak saklanır.

## 8.0.0 · Political Management GUI Update

- `/hnc` yönetim paneli, oyuncu istatistikleri, belediye sakinleri, üye kasabalar ve ulusal ekonomi ekranları eklendi.
- `/t`, `/n`, `/town` ve `/nation` bilgi ve liste komutları, uyumlu oyunculara sunucudan güncel bir sayfa gönderir.
- Rehberler ad, nüfus ve doğrulanmış chunk sayısına göre iki yönlü sıralanabilir. Devletler ayrıca kasaba sayısı ve güncel kurla TRY cinsinden toplam hazine değerine göre karşılaştırılır.
- Yönetim işlemleri mevcut sunucu komutlarını ve yetki kontrollerini kullanır. Dağıtma, görev devri ve üyelik sonlandırma için onay ekranı eklendi.
- Türkçe ve İngilizce arayüz metinleri, dönem temalı simgeler, arama ve sayfalama eklendi. Dünya kayıt biçimi korundu.

## 7.0.0 · Gold-Based Settlement Update

- Şehir kurma, devlet kurma ve şehir chunk claim işlemleri için doğrudan vanilla Minecraft Altın Külçesi (`minecraft:gold_ingot`) maliyeti eklendi. Mevcut ulusal para, para basımı, döviz, enflasyon, ticaret ve banka sistemleri bozulmadan korundu.
- `/town create <ad>` varsayılan olarak envanterden **2 Altın Külçesi** tahsil eder ve oyuncunun bulunduğu ilk şehir chunk'ını OPAC üzerinden ücretsiz olarak sahiplenir. Kuruluş veya ilk claim başarısız olursa altın alınmaz.
- `/town claim` şehir büyüklüğünden ve devlet üyeliğinden bağımsız olarak sabit **1 Altın Külçesi** bedel alır. Aynı chunk iki kez ücretlendirilmez, başarısız işlemlerde altın kaybolmaz ve varsayılan olarak `/town unclaim` altın iadesi yapmaz.
- `/nation create <ad>` varsayılan olarak envanterden **128 Altın Külçesi (2 stack)** tahsil eder; başka bir devletin varlığına ihtiyaç duymadan ilk devlet sıfırdan kurulabilir.
- Sunucu ayarlarına (`serverconfig/historical_nations-server.toml`) `[economy] enableGoldCosts`, `[town] creationGoldCost`, `[nation] creationGoldCost`, `[claims] claimGoldCost` ve `[claims] refundOnUnclaim` seçenekleri eklendi. Önceden kurulmuş şehir, devlet ve claim kayıtlarına geriye dönük ücret uygulanmaz.

## 0.6.0 · Uluslararası ticaret ve gümrük

- Devlet vatandaşları ana ellerindeki eşyayı belirli bir oyuncuya mevcut para birimleriyle satabilir. Alıcı, gümrük dahil toplamı kabulden önce görür.
- Devlet liderleri ithalat vergisi belirleyebilir ve diğer devletlerle kayıtlı ticarete ambargo koyabilir.
- Uluslararası işlemler, gümrük gelirleri ve ticaret ortakları dünya kaydında saklanır. Satış bedeli mevcut ekonomik faaliyet hesabına eklenir.

## 0.5.0 · Ulusal paralar ve merkez bankaları

- v0.4.0 bakiyeleri, vergileri ve ilanları ortak TRY olarak korunur. Oyuncu, belediye ve devlet hesapları aynı anda birden fazla para tutabilir.
- Liderler kalıcı ulusal para kodu oluşturabilir, günlük limit içinde hazineye para basabilir ve politika faizi belirleyebilir. Dağılan devletlerin paraları tarihsel kayıtta kalır.
- Döviz havuzları oyuncuların aktardığı rezervleri kullanır. Kur, fiyat endeksi ve isteğe bağlı gider endekslemesi günlük hesaplanır.

## 0.4.0 · Ekonomi ve bankacılık

- Oyuncu cüzdanı, belediye bankası, devlet hazinesi, işlem geçmişi ve operatör komutları eklendi. Para birimi, ilk giriş ödeneği ve kurum tasfiyesi sunucu ayarlarından seçilebilir.
- Ücretli plot ve quarter satışlarında bedel önceki sahibine veya belediyeye aktarılır. Sıfır fiyatla ücretsiz tahsis sürer.
- Günlük sabit vergi ve bakım gideri ilk kurulumda kapalıdır. Eksik tahsilat kayıt altına alınır. Son tahsilat günü yeniden başlatmada korunur.
- Sunucu tarafı ekonomi API’si bakiye, ödeme, yetkili para çekme ve para yatırma işlemlerini sunar. Bakiyeler mülklerle aynı SavedData dosyasında saklanır.

## 0.3.0 · Belediye ve parseller

- Başkan yardımcısı atama, vatandaş çıkarma ve şehir açıklaması.
- Doğrulanmış şehir chunk’larında plotlar, ortak izin grupları, tür kuralları, ücretsiz tahsis ve fiyatlı teklifler.
- Birden çok hacim içeren 3D alt parseller, seçim aracı, düzenleme, birleştirme, sınır parçacıkları ve giriş bildirimi.
- OPAC üzerinde konuma göre oyuncu erişimi, piston, patlama, vanilla sıvı ve hopper sınır kontrolleri.
- v0.2.0 dünya yükseltmesi ve diğer modlar için salt okunur mülk sorguları.

## 0.2.0 · Şehir arazileri

- Belediye başkanları `/town claim` ve `/town unclaim` ile şehir adına OPAC chunk'ları yönetebilir. `/town claims` doğrulanmış arazi sayısını, `/town claiminfo` bulunulan chunk'ın şehrini gösterir.
- Vatandaşların şehir arazilerine erişimi güncel üyelik üzerinden OPAC'ye bağlandı. Mevcut kişisel party üyelikleri korunur.
- Varsayılan şehir kotası 16 chunk'tır. OPAC'nin oyuncu izinleri, kişisel kapasitesi ve alt profil sınırı ayrıca uygulanır.
- Aktif şehir claim'leri başkan devrini durdurur. Şehir dağıtılırken yalnızca sahibi ve alt profili doğrulanmış şehir arazileri bırakılır.
- Şehir–claim bağlantıları dünya kaydında boyuta göre tutulur. Eski dünya kayıtları otomatik okunur. OPAC ile uyuşmayan bağlantılar başlangıçta ve işlemler sırasında temizlenir.

## 0.1.0 · İlk prototip

- Şehirler, devletler, vatandaşlık, davetler, belediye başkanlığı devri ve kalıcı dünya kayıtları.
- Salt okunur Java API, Türkçe ve İngilizce komut mesajları ve OPAC sahipliğini gösteren `/town claimstatus`.

## 14.0.0-alpha.1 — Living Nations development checkpoint

Added persistent NPC identities, optional property-owner bed designations, municipal food inventories, online immigration scheduling and population views. Player membership and political eligibility retain their existing rules. See DEVELOPMENT_PROGRESS.md for verification and outstanding release work.

## 14.1.0-alpha.1 - Workforce preview

Added /town workforce, town and national workforce counts, optional Workers profession detection and per-citizen employment persistence. The registry supports reservation, rollback and recovery quarantine. Native hiring and production integration remain pending.

## 14.1.0-alpha.2 - Native Workers integration

Connected registered civilian hiring to native Workers trades with persistent identity and inventory transfer. Added a Workforce tab with employer controls, real inventory food donations, dismissal and re-hiring. Added target parcel checks for farming, block breaking and native storage, including cached transfer targets. Employer attribution allows authorized native harvests through OPaC. Dedicated tests exercise the native hiring and harvest methods with actual entities and blocks. Broader client and profession acceptance testing remains open.

## 14.2.0 - National Manpower, Military Recruitment & Unified Military Command

- **National manpower.** Quota = floor(living adult NPC citizens × conscription percentage / 100); remaining = max(0, quota − active soldiers − recruitments in progress); available = min(remaining, eligible civilians). Children and human players are never counted as manpower; employed workers must leave employment first. Cached per nation (2 s), computed from the citizen registry only — no entity scans, no chunk loading.
- **Seven conscription laws** (configurable percentages): Disarmed Nation 0 %, Volunteer Only 5 % (default), Limited 10 %, Extensive 25 %, Service by Requirement 40 %, All Adults Serve 50 %, Scraping the Barrel 100 %. Total mobilisation requires an ongoing war (configurable). Parliamentary nations change the law through a regular bill (`BillType.MILITARY_SERVICE`, `EffectKind.SET_MILITARY_SERVICE_LAW`, repeal-safe recomputation); nations without a parliament use executive decree by the head of state. A law change never creates or disbands soldiers. Changes are recorded in the World Chronicle.
- **Transactional recruitment** of registered citizens into native Villager Recruits soldiers: authority, eligibility, class, manpower, funds and unit limit are validated first; the citizen keeps the same persistent Citizen UUID, name, home town and belongings; native cost (or optional HNC treasury funding, off by default) is charged once; any failure rolls back entity, inventory, payment and registry. Crash recovery on server start resolves interrupted conversions.
- **Demobilisation and casualties.** Discharge returns the same citizen as a civilian villager and hands equipment to the official. Deaths are counted exactly once and drive chronicle milestones.
- **Independent Recruits factions disabled.** Faction creation, membership, join requests, editing, diplomacy, treaties, embargoes and claims are refused server-side (packets, static entry points, vanilla `/team` hook) with an EN/TR message; faction/diplomacy/treaty/claim screens and the faction button are hidden on the client. Native sieges and claim protection are suspended; legacy data is kept and can be backed up and previewed for migration (`/hnc admin military migration preview|apply`). Hiring, groups, formations, orders, equipment, combat AI, patrols and Workers are untouched.
- **HNC friend-or-foe.** Recruits damage/targeting decisions follow HNC nations: same nation and allies are protected, neutral nations and stateless players are never automatic enemies, hostility requires an active HNC war inside the war window and outside truces, server PvP is respected, monsters keep native behaviour. Recruits can no longer start wars on its own.
- **Bypass prevention.** Native hiring of soldier types outside HNC conversion (noble trades, menus, direct spawning, profession-block conversion of citizens) is refused; creative operators may still hire for administration, and each such hire is audited. Noble-trade hiring of a registered citizen is routed through the HNC conversion without charging a second time.
- **Military Command screen** (Overview, Recruitment, Army, Laws) using the original HOI4 window, tab, button, idea frame, manpower and conscription-law icons; law states are shown with symbols and text, not colour alone; tooltips explain quotas, constitutional requirements and that laws never spawn units. Sneak + use on a citizen opens Recruitment focused on that person. Commands `/military`, `/manpower`; Military button in the own-nation dossier; `/n info` chat link; admin tools under `/hnc admin military`.
- **Manpower HUD** with the original topbar manpower icon left of the date bar, tooltip and click-through while chat is open, optional keybinding toggle.
- Config `historical_nations-military.toml` (`recruitsIntegration`, `manpower`, `militaryHud`, `militaryInterface`). Complete English and Turkish localisation.
