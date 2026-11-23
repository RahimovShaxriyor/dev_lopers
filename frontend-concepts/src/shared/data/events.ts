import type { DemoEvent, HallLayout } from '../types';

/*
 * DEMO DATA. Invented events with invented venues and prices - nothing here comes from a real organiser.
 * Shapes follow the backend API, so the real frontend can replace this file with API calls.
 */

const theatreHall: HallLayout = {
  rows: 10,
  seatsPerRow: 16,
  zones: [
    { id: 'vip', rows: 2, priceMinor: 45_000_000 },
    { id: 'parterre', rows: 5, priceMinor: 25_000_000 },
    { id: 'balcony', rows: 3, priceMinor: 15_000_000 },
  ],
};

const arena: HallLayout = {
  rows: 12,
  seatsPerRow: 20,
  zones: [
    { id: 'vip', rows: 2, priceMinor: 80_000_000 },
    { id: 'parterre', rows: 6, priceMinor: 40_000_000 },
    { id: 'balcony', rows: 4, priceMinor: 20_000_000 },
  ],
};

const conferenceHall: HallLayout = {
  rows: 8,
  seatsPerRow: 14,
  zones: [
    { id: 'vip', rows: 2, priceMinor: 60_000_000 },
    { id: 'parterre', rows: 6, priceMinor: 30_000_000 },
  ],
};

export const DEMO_EVENTS: readonly DemoEvent[] = [
  {
    id: 1,
    title: 'Silk Road Symphony',
    description: {
      uz: 'Simfonik orkestr va milliy cholgʻular bitta sahnada: Buyuk Ipak yoʻli ohanglari zamonaviy talqinda.',
      ru: 'Симфонический оркестр и национальные инструменты на одной сцене: мелодии Великого шёлкового пути в современной аранжировке.',
      en: 'A symphony orchestra and traditional instruments on one stage: melodies of the Silk Road, newly arranged.',
    },
    venue: 'Grand Concert Hall',
    city: { uz: 'Toshkent', ru: 'Ташкент', en: 'Tashkent' },
    startsAt: '2027-03-14T14:00:00Z',
    status: 'PUBLISHED',
    category: 'concert',
    minPriceMinor: 15_000_000,
    durationMinutes: 120,
    palette: ['#7c3aed', '#22d3ee', '#f472b6'],
    hall: theatreHall,
  },
  {
    id: 2,
    title: 'Neon Nights Festival',
    description: {
      uz: 'Uch sahna, oʻn ikki DJ va tun boʻyi yorugʻlik shousi. Ochiq osmon ostidagi elektron musiqa festivali.',
      ru: 'Три сцены, двенадцать диджеев и световое шоу до утра. Фестиваль электронной музыки под открытым небом.',
      en: 'Three stages, twelve DJs and a light show until dawn. An open-air electronic music festival.',
    },
    venue: 'Riverside Open Air',
    city: { uz: 'Toshkent', ru: 'Ташкент', en: 'Tashkent' },
    startsAt: '2027-05-22T15:00:00Z',
    status: 'PUBLISHED',
    category: 'festival',
    minPriceMinor: 20_000_000,
    durationMinutes: 480,
    palette: ['#2563eb', '#a855f7', '#22c55e'],
    hall: arena,
  },
  {
    id: 3,
    title: 'DevConf Central Asia',
    description: {
      uz: 'Dasturchilar uchun ikki kunlik konferensiya: arxitektura, AI va yuqori yuklamali tizimlar haqida 30 ta maʼruza.',
      ru: 'Двухдневная конференция для разработчиков: 30 докладов об архитектуре, AI и высоконагруженных системах.',
      en: 'A two-day developer conference: 30 talks on architecture, AI and high-load systems.',
    },
    venue: 'Expo Center, Hall B',
    city: { uz: 'Toshkent', ru: 'Ташкент', en: 'Tashkent' },
    startsAt: '2027-04-08T05:00:00Z',
    status: 'PUBLISHED',
    category: 'conference',
    minPriceMinor: 30_000_000,
    durationMinutes: 540,
    palette: ['#0ea5e9', '#14b8a6', '#facc15'],
    hall: conferenceHall,
  },
  {
    id: 4,
    title: 'The Last Caravan',
    description: {
      uz: 'Samarqand haqida drama: savdogarlar karvoni, sevgi va tanlov. Rejissyorning yangi talqini.',
      ru: 'Драма о Самарканде: караван торговцев, любовь и выбор. Новая постановка режиссёра.',
      en: 'A drama about Samarkand: a merchant caravan, love and a hard choice. A new staging.',
    },
    venue: 'Registan Stage',
    city: { uz: 'Samarqand', ru: 'Самарканд', en: 'Samarkand' },
    startsAt: '2027-03-28T13:30:00Z',
    status: 'PUBLISHED',
    category: 'theatre',
    minPriceMinor: 15_000_000,
    durationMinutes: 150,
    palette: ['#b45309', '#f59e0b', '#7c2d12'],
    hall: theatreHall,
  },
  {
    id: 5,
    title: 'Jazz on the Roof',
    description: {
      uz: 'Kechki shahar manzarasi fonida jonli jaz: kvartet, vokal va improvizatsiya.',
      ru: 'Живой джаз на фоне вечернего города: квартет, вокал и импровизация.',
      en: 'Live jazz above the evening city: a quartet, vocals and improvisation.',
    },
    venue: 'Sky Terrace',
    city: { uz: 'Toshkent', ru: 'Ташкент', en: 'Tashkent' },
    startsAt: '2027-06-05T15:30:00Z',
    status: 'PUBLISHED',
    category: 'concert',
    minPriceMinor: 15_000_000,
    durationMinutes: 100,
    palette: ['#1e3a8a', '#f59e0b', '#ec4899'],
    hall: theatreHall,
  },
  {
    id: 6,
    title: 'Pamir Ultra Run',
    description: {
      uz: 'Togʻ yoʻllari boʻylab 50 km yugurish. Tomoshabinlar uchun marra hududidagi tribunalar.',
      ru: 'Забег на 50 км по горным тропам. Трибуны для зрителей в зоне финиша.',
      en: 'A 50 km mountain trail race. Spectator stands at the finish area.',
    },
    venue: 'Chimgan Finish Arena',
    city: { uz: 'Chimyon', ru: 'Чимган', en: 'Chimgan' },
    startsAt: '2027-07-10T02:00:00Z',
    status: 'PUBLISHED',
    category: 'sport',
    minPriceMinor: 20_000_000,
    durationMinutes: 600,
    palette: ['#059669', '#38bdf8', '#f97316'],
    hall: arena,
  },
  {
    id: 7,
    title: 'Bukhara Lights',
    description: {
      uz: 'Qadimiy devorlarga proyeksiya qilingan shou: musiqa, yorugʻlik va shahar tarixi.',
      ru: 'Проекционное шоу на древних стенах: музыка, свет и история города.',
      en: 'A projection show on ancient walls: music, light and the history of the city.',
    },
    venue: 'Ark Fortress Square',
    city: { uz: 'Buxoro', ru: 'Бухара', en: 'Bukhara' },
    startsAt: '2027-09-18T15:00:00Z',
    status: 'PUBLISHED',
    category: 'festival',
    minPriceMinor: 20_000_000,
    durationMinutes: 90,
    palette: ['#c026d3', '#fb923c', '#0ea5e9'],
    hall: arena,
  },
  {
    id: 8,
    title: 'Product Design Summit',
    description: {
      uz: 'Dizaynerlar va mahsulot menejerlari uchun bir kunlik sammit: amaliy keyslar va workshoplar.',
      ru: 'Однодневный саммит для дизайнеров и продакт-менеджеров: практические кейсы и воркшопы.',
      en: 'A one-day summit for designers and product managers: case studies and workshops.',
    },
    venue: 'Hyatt Ballroom',
    city: { uz: 'Toshkent', ru: 'Ташкент', en: 'Tashkent' },
    startsAt: '2027-10-02T05:00:00Z',
    status: 'PUBLISHED',
    category: 'conference',
    minPriceMinor: 30_000_000,
    durationMinutes: 480,
    palette: ['#db2777', '#8b5cf6', '#f8fafc'],
    hall: conferenceHall,
  },
];
