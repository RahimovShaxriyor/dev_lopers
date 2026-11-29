-- Demo poster ("afisha") for the "dev" profile only (db/seed; the prod profile refuses this location -
-- ProductionProfileGuard).
--
-- DEMO DATA - MUST BE REPLACED BEFORE THE PUBLIC LAUNCH. Venues are real Tashkent places and the line-ups name
-- real artists (decision A2), but none of these events is real: every row has the tag 'demo'. The photos are
-- free Unsplash stock photos of crowds and stages (frontend/public/images/events/CREDITS.md), not the artists.
--
-- Re-applied on every start: ${flyway:timestamp} changes the checksum of this repeatable migration, so the
-- dates below (relative to now()) stay from next week to ~9 weeks ahead (flyway_schema_history gets one more row per
-- start - accepted for the local dev profile). Run time: ${flyway:timestamp}.
-- The rows have fixed ids (seat-service demo seats reference them) and are upserted, so a re-run never
-- duplicates them. Ids 1-3 are the first demo events (kept so that old local data and links stay valid); the
-- rest use the reserved range 900001-900027, far above the ids the sequence gives to events created through the
-- API (the sequence is not moved past that range, see the end; a dev database would need ~900 000 created
-- events before the sequence reaches it).
-- A re-run updates a row only while it is a demo row: owned by the administrators (organizer_id NULL - every
-- event created through the API has an owner) and not CANCELLED. An organizer's event is never overwritten, a
-- cancelled demo event stays final. The status is otherwise kept (an admin who unpublishes a demo event keeps
-- it a draft), except COMPLETED: the completion job closes a demo event 12 h after its start, and the restart
-- brings it back with its next date and seed status, so the poster does not empty while the stack runs.
-- Content and date are put back on every start: admin edits of demo events are reset, and a demo event moves to
-- its new date even when tickets were bought for it (local demo only).
--
-- Dates: Asia/Tashkent wall-clock time, stored as UTC (timestamptz). "week" 0 = the week that starts next
-- Monday, "dow" 0 = Monday ... 6 = Sunday. Club nights Fri/Sat 22:00-23:00, concerts and jazz 19:00-20:00,
-- open air in the daytime.
--
-- Content language: the event model has one description, no translations - Russian (main audience) with a
-- short Uzbek line. Translated event content is future work.
WITH base AS (
    SELECT date_trunc('week', now() AT TIME ZONE 'Asia/Tashkent') + INTERVAL '7 days' AS monday
),
demo (id, title, description, venue, week, dow, hh, mi, status, category, lineup, age_limit, tags, image) AS (
    VALUES
    (1, 'Jazz Night Tashkent',
     'Вечер живого джаза в большом зале: стандарты Эллингтона и Колтрейна, босса-нова и авторские пьесы ташкентских музыкантов. Мягкий свет, рояль и контрабас - лучший способ провести вечер вдвоём или с друзьями. / Jonli jazz kechasi: klassik standartlar va toshkentlik musiqachilarning mualliflik asarlari.',
     'Дворец искусств «Туркистон»', 3, 3, 19, 30, 'PUBLISHED', 'JAZZ',
     ARRAY['Tashkent Jazz Quartet', 'Silk Road Big Band'], 12, ARRAY['jazz', 'live', 'demo'], 'jazz-quartet-stage'),
    (2, 'Rauf & Faik',
     'Большой сольный концерт Rauf & Faik: «Детство», «Я люблю тебя давно» и новые песни в живом звучании. Световое шоу на всю арену и хор из тысяч голосов. / Rauf & Faik katta yakkaxon konserti: yorugʻlik shousi va jonli ijro.',
     'Humo Arena', 1, 5, 20, 0, 'PUBLISHED', 'CONCERT',
     ARRAY['Rauf & Faik'], 12, ARRAY['pop', 'arena', 'demo'], 'arena-show'),
    (3, 'Алексей Квашонкин. Новый стендап',
     'Черновик: стендап-концерт с новой программой. Продажа билетов откроется после подтверждения даты. / Yangi stendap dasturi - sana tasdiqlangach chiptalar sotuvga chiqadi.',
     'SAHNA stand-up club', 6, 4, 20, 0, 'DRAFT', 'STANDUP',
     ARRAY['Алексей Квашонкин'], 18, ARRAY['standup', '18+', 'demo'], 'standup-red-stage'),
    (900001, 'Techno Pulse: Warehouse Edition',
     'Главная техно-ночь месяца: тяжёлый бит, лазеры и дым до рассвета. Индустриальный звук, мощная акустика и танцпол, который не остывает до утра. Фейс-контроль, 18+. / Oyning asosiy texno kechasi: lazerlar va tonggacha raqs.',
     'Opera Club', 0, 4, 23, 0, 'PUBLISHED', 'CLUB',
     ARRAY['KAS:ST', 'Opera Residents'], 18, ARRAY['techno', 'lasers', 'night', 'demo'], 'techno-green-lasers'),
    (900002, 'Neon Saturday',
     'Неоновая вечеринка: светящийся грим на входе, UV-свет и плейлист из главных танцевальных хитов. Приходите в белом - будет ярко. / Neon kecha: UV yorugʻlik va eng mashhur raqs xitlari.',
     'Cotton Club', 0, 5, 22, 0, 'PUBLISHED', 'PARTY',
     ARRAY['Cotton Club Residents'], 18, ARRAY['neon', 'dance', 'demo'], 'techno-neon-diamond'),
    (900003, 'CREAM SODA',
     'CREAM SODA впервые с полной программой в Ташкенте: «Никаких больше вечеринок», «Плачу на техно» и новый альбом. Живые синтезаторы и визуальное шоу. / CREAM SODA Toshkentda toʻliq dastur bilan.',
     'Дворец «Дружба народов»', 1, 4, 20, 0, 'PUBLISHED', 'CONCERT',
     ARRAY['CREAM SODA'], 16, ARRAY['electronic', 'pop', 'demo'], 'concert-blue-glow'),
    (900004, 'Jazz & Wine: вечер стандартов',
     'Камерный вечер в театре: саксофон, фортепиано и контрабас, любимые стандарты и импровизация. Небольшой зал - каждый ряд как первый. / Kamer jazz kechasi: saksofon, fortepiano va kontrabas.',
     'Театр «Ильхом»', 1, 3, 19, 30, 'PUBLISHED', 'JAZZ',
     ARRAY['Ilkhom Jazz Trio'], 12, ARRAY['jazz', 'saxophone', 'demo'], 'jazz-saxophone'),
    (900005, 'StandUp Uz: большой концерт',
     'Лучшие комики StandUp Uz в одном вечере: проверенный материал, новые шутки и немного импровизации с залом. Строго 18+. / StandUp Uz eng yaxshi komiklari bir kechada.',
     'SAHNA stand-up club', 1, 6, 19, 0, 'PUBLISHED', 'STANDUP',
     ARRAY['StandUp Uz'], 18, ARRAY['standup', 'comedy', 'demo'], 'standup-red-stage'),
    (900006, 'House Session: Nooriyah',
     'Мелодичный хаус и deep от Nooriyah - сет, который сочетает восточные мотивы и клубный грув. Коктейли, панорамный зал и хорошая компания. / Nooriyah - melodik haus va sharqona ohanglar.',
     'Oko, Буюк Ипак Йули', 2, 4, 22, 0, 'PUBLISHED', 'CLUB',
     ARRAY['Nooriyah'], 18, ARRAY['house', 'deep', 'demo'], 'club-hands-up'),
    (900007, 'Tashkent Sound Festival',
     'Фестиваль на всю арену: шесть часов музыки, три хедлайнера и большое шоу с пиротехникой. Фуд-корт и зоны отдыха внутри. / Butun arena boʻylab festival: uchta xedlayner va katta shou.',
     'Humo Arena', 2, 5, 18, 0, 'PUBLISHED', 'FESTIVAL',
     ARRAY['Ваня Дмитриенко', 'Fly Project', 'Shahzoda'], 12, ARRAY['festival', 'pop', 'demo'], 'festival-purple-crowd'),
    (900008, 'Sunday Open Air',
     'Дневной open air в амфитеатре Tashkent City Park: живая музыка, фуд-траки и горячие напитки. Вход для семей с детьми. / Tashkent City Parkda kunduzgi ochiq osmon ostidagi konsert.',
     'Tashkent City Park, амфитеатр', 2, 6, 15, 0, 'PUBLISHED', 'OPEN_AIR',
     ARRAY['Rayhon'], 0, ARRAY['open-air', 'family', 'demo'], 'open-air-lawn'),
    (900009, 'Disco 90s',
     'Вечеринка в стиле 90-х: живой бэнд, зеркальный шар и хиты, под которые танцевали наши родители. Дресс-код - яркий. / 90-yillar uslubidagi kecha: jonli guruh va disko xitlar.',
     'CMI Bar', 3, 4, 22, 0, 'PUBLISHED', 'PARTY',
     ARRAY['CMI Live Band'], 18, ARRAY['disco', '90s', 'demo'], 'live-band-disco-ball'),
    (900010, 'Deep Techno Night',
     'Глубокое и гипнотическое техно в полной темноте: минимум света, максимум звука. Для тех, кто приходит слушать. / Chuqur va gipnotik texno - minimal yorugʻlik, maksimal ovoz.',
     'Opera Club', 3, 5, 23, 0, 'PUBLISHED', 'CLUB',
     ARRAY['Opera Residents'], 18, ARRAY['techno', 'deep', 'demo'], 'techno-warehouse'),
    (900011, 'Юлдуз Усманова',
     'Большой концерт Юлдуз Усмановой: главные песни разных лет и новые композиции с живым оркестром. / Yulduz Usmonova katta konserti - jonli orkestr bilan.',
     'Дворец «Дружба народов»', 3, 6, 19, 0, 'PUBLISHED', 'CONCERT',
     ARRAY['Юлдуз Усманова'], 0, ARRAY['estrada', 'live', 'demo'], 'concert-cups-up'),
    (900012, 'Tynda Music: рок-вечер',
     'Рок-вечер с Tynda Music: гитары, драйв и песни, которые знает весь зал. Звук как на стадионе, атмосфера как в клубе. / Tynda Music bilan rok kechasi.',
     'Дворец искусств «Туркистон»', 4, 3, 20, 0, 'PUBLISHED', 'CONCERT',
     ARRAY['Tynda Music'], 12, ARRAY['rock', 'live', 'demo'], 'rock-guitar-stage'),
    (900013, 'Glow Party',
     'Самая яркая вечеринка сезона: световые инсталляции, конфетти на дропе и резиденты клуба до утра. / Mavsumning eng yorqin kechasi: yorugʻlik installyatsiyalari va tonggacha raqs.',
     'Cotton Club', 4, 5, 22, 0, 'PUBLISHED', 'PARTY',
     ARRAY['Cotton Club Residents', 'Guest DJ'], 18, ARRAY['party', 'lights', 'demo'], 'club-light-crown'),
    (900014, 'Electronic Art Night',
     'Электроника и современное искусство на двух сценах: live-сеты, видеоарт и инсталляции по всему дворцу. / Ikki sahnada elektron musiqa va zamonaviy sanʼat.',
     'Дворец искусств «Туркистон»', 4, 4, 21, 0, 'PUBLISHED', 'FESTIVAL',
     ARRAY['Nooriyah', 'KAS:ST'], 18, ARRAY['electronic', 'art', 'demo'], 'festival-pink-screens'),
    (900015, 'Ян Зубков. Стендап-концерт',
     'Сольный стендап-концерт Яна Зубкова: истории из жизни, наблюдения и общение с залом. Строго 18+. / Yan Zubkovning yakkaxon stendap konserti.',
     'SAHNA stand-up club', 5, 3, 20, 0, 'PUBLISHED', 'STANDUP',
     ARRAY['Ян Зубков'], 18, ARRAY['standup', 'comedy', 'demo'], 'standup-red-stage'),
    (900016, 'Swing Big Band',
     'Биг-бэнд из 17 музыкантов: свинг, Гленн Миллер и Каунт Бейси. Можно слушать, а можно танцевать - перед сценой будет место. / 17 musiqachidan iborat big-bend: sving va raqs.',
     'Дворец международных форумов «Узбекистан»', 5, 4, 19, 0, 'PUBLISHED', 'JAZZ',
     ARRAY['Silk Road Big Band'], 6, ARRAY['jazz', 'swing', 'demo'], 'jazz-quartet-stage'),
    (900017, 'Techno Pulse #2',
     'Вторая глава Techno Pulse: красные лазеры, гости из Алматы и резиденты Opera Club. Всю ночь без пауз. / Techno Pulse ikkinchi qism: tun boʻyi texno.',
     'Opera Club', 5, 5, 23, 0, 'PUBLISHED', 'CLUB',
     ARRAY['KAS:ST', 'Opera Residents'], 18, ARRAY['techno', 'night', 'demo'], 'club-red-lasers'),
    (900018, 'Диана Арбенина и «Ночные снайперы»',
     'Диана Арбенина и «Ночные снайперы» с программой лучших песен: от «31-й весны» до новых треков. Электричество и драйв. / Diana Arbenina va «Nochnye snaypery» konserti.',
     'Спорткомплекс «Юнусабад»', 6, 5, 19, 0, 'PUBLISHED', 'CONCERT',
     ARRAY['Диана Арбенина', 'Ночные снайперы'], 12, ARRAY['rock', 'demo'], 'rock-horns-up'),
    (900019, 'Open Air: Food & Music',
     'Дневной фестиваль еды и музыки: акустические сеты, плов от лучших поваров города и детская зона. / Ovqat va musiqa festivali: akustik setlar va bolalar maydonchasi.',
     'Tashkent City Park, амфитеатр', 6, 6, 14, 0, 'PUBLISHED', 'OPEN_AIR',
     ARRAY['Tashkent Acoustic Club'], 0, ARRAY['open-air', 'food', 'demo'], 'open-air-lawn'),
    (900020, 'Latino Night',
     'Сальса, бачата и реггетон: мастер-класс в начале вечера, потом танцпол до утра. Можно прийти без пары. / Salsa, bachata va reggeton kechasi.',
     'Oko, Буюк Ипак Йули', 6, 4, 22, 0, 'PUBLISHED', 'PARTY',
     ARRAY['DJ Latino Tashkent'], 18, ARRAY['latino', 'dance', 'demo'], 'edm-confetti'),
    (900021, 'King Macarella',
     'King Macarella на большой сцене: танцевальные хиты, ремиксы и шоу с конфетти. Самый громкий вечер на арене. / King Macarella katta sahnada.',
     'Humo Arena', 7, 5, 20, 0, 'PUBLISHED', 'CONCERT',
     ARRAY['King Macarella'], 16, ARRAY['edm', 'arena', 'demo'], 'festival-main-stage'),
    (900022, 'House Classics Afterparty',
     'Классика хауса 90-х и 2000-х: Chicago, garage и диско-хаус. Уютный зал и долгий сет до закрытия. / 90-va 2000-yillar haus klassikasi.',
     'CMI Bar', 7, 4, 23, 0, 'PUBLISHED', 'CLUB',
     ARRAY['CMI Residents'], 18, ARRAY['house', 'classics', 'demo'], 'club-hands-up'),
    (900023, 'Saxophone Stories',
     'Вечер саксофона: от блюза до современного джаза, истории о музыке между пьесами. Камерный зал и живой звук. / Saksofon kechasi: blyuzdan zamonaviy jazzgacha.',
     'Театр «Ильхом»', 7, 3, 19, 30, 'PUBLISHED', 'JAZZ',
     ARRAY['Ilkhom Jazz Trio'], 12, ARRAY['jazz', 'saxophone', 'demo'], 'jazz-saxophone'),
    (900024, 'Tashkent Rock Fest',
     'Рок-фестиваль на арене: пять групп, мош-пит перед сценой и общая песня в финале. / Arenada rok festivali: beshta guruh.',
     'Humo Arena', 8, 5, 17, 0, 'PUBLISHED', 'FESTIVAL',
     ARRAY['Tynda Music', 'Ночные снайперы'], 16, ARRAY['rock', 'festival', 'demo'], 'rock-crowd-surf'),
    (900025, 'ImprovUzbek: импровизация',
     'Шоу импровизации: сюжеты придумывает зал, актёры играют без сценария. Каждый вечер - премьера. / Improvizatsiya shousi: syujetni zal oʻylab topadi.',
     'SAHNA stand-up club', 8, 4, 20, 0, 'PUBLISHED', 'STANDUP',
     ARRAY['ImprovUzbek'], 18, ARRAY['improv', 'comedy', 'demo'], 'standup-red-stage'),
    (900026, 'Pop Hits Party',
     'Все главные поп-хиты в одну ночь: караоке-блок в начале и танцпол до утра. / Bir kechada barcha pop-xitlar: karaoke va raqs.',
     'Cotton Club', 8, 5, 22, 0, 'PUBLISHED', 'PARTY',
     ARRAY['Cotton Club Residents'], 18, ARRAY['pop', 'karaoke', 'demo'], 'concert-cups-up'),
    (900027, 'Shahzoda',
     'Сольный концерт Shahzoda: хиты на узбекском и русском, живой бэнд и танцевальное шоу. / Shahzodaning yakkaxon konserti.',
     'Дворец «Дружба народов»', 5, 6, 19, 0, 'PUBLISHED', 'CONCERT',
     ARRAY['Shahzoda'], 6, ARRAY['pop', 'live', 'demo'], 'concert-blue-glow')
)
INSERT INTO events (id, title, description, venue, starts_at, status, image_url, category, lineup, age_limit, city,
                    tags, created_at, updated_at)
SELECT d.id, d.title, d.description, d.venue,
       (b.monday + make_interval(days => d.week * 7 + d.dow, hours => d.hh, mins => d.mi)) AT TIME ZONE 'Asia/Tashkent',
       d.status, '/images/events/' || d.image || '-card.webp', d.category, d.lineup, d.age_limit, 'Tashkent', d.tags,
       now(), now()
FROM demo d
         CROSS JOIN base b
ON CONFLICT (id) DO UPDATE SET title       = EXCLUDED.title,
                               description = EXCLUDED.description,
                               venue       = EXCLUDED.venue,
                               starts_at   = EXCLUDED.starts_at,
                               image_url   = EXCLUDED.image_url,
                               category    = EXCLUDED.category,
                               lineup      = EXCLUDED.lineup,
                               age_limit   = EXCLUDED.age_limit,
                               city        = EXCLUDED.city,
                               tags        = EXCLUDED.tags,
                               updated_at  = now(),
                               status      = CASE events.status WHEN 'COMPLETED' THEN EXCLUDED.status
                                                                    ELSE events.status END,
                               version     = events.version + 1
WHERE events.organizer_id IS NULL
  AND events.status IN ('PUBLISHED', 'DRAFT', 'COMPLETED');

-- Move the identity sequence past ids 1-3 and the existing events so that new events do not collide, but not
-- into the reserved demo range (900001+): new events keep small ids.
SELECT setval(pg_get_serial_sequence('events', 'id'), GREATEST((SELECT MAX(id) FROM events WHERE id < 900000), 1));
