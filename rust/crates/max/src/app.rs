//! The app's state, which lives on the UI thread, starting it, and moving between the screens.

pub mod cards;
mod hero;

use std::cell::RefCell;
use std::collections::{HashMap, HashSet, VecDeque};
use std::rc::Rc;
use std::sync::Arc;
use std::time::{Duration, Instant};

use reqwest::Client;
use slint::{ComponentHandle, Image, ModelRc, SharedString, Timer, TimerMode, VecModel};
use tokio::runtime::Runtime;
use tokio::sync::mpsc;
use tokio::task::JoinHandle;

use crate::art;
use crate::browse::Folder;
use crate::home::keeping::Keeping;
use crate::home::roster::LIST;
use crate::home::{Item, ShelfData};
use crate::page::Action;
use crate::pictures::{self, Key, Pictures};
use crate::playback::{Ahead, Playing, Sheet};
use crate::settings::Setting;
use crate::setup::Setup;
use crate::sources::{self, CatalogRequest, Source};
use crate::store::Store;
use crate::titles::{Details, Episode, Title};
use crate::torrents::Torrents;
use crate::{AddonRow, Card, MainWindow, Platform, Screen, Shelf, Ui};
pub use cards::Place;

thread_local! {
    static APP: RefCell<Option<App>> = const { RefCell::new(None) };
}

/// Runs on the app's state. Ignored while the app is closing, or if the state is already in use.
pub fn with<T: Default>(action: impl FnOnce(&mut App) -> T) -> T {
    APP.with(|app| match app.try_borrow_mut() {
        Ok(mut app) => app.as_mut().map(action).unwrap_or_default(),
        Err(_) => T::default(),
    })
}

/// Like [`with`], from any thread.
pub fn post(action: impl FnOnce(&mut App) + Send + 'static) {
    let _ = slint::invoke_from_event_loop(move || with(action));
}

/// Asks the app something from a task.
pub async fn still(question: impl FnOnce(&App) -> bool + Send + 'static) -> bool {
    let (reply, answer) = tokio::sync::oneshot::channel();
    post(move |app| {
        let _ = reply.send(question(app));
    });
    answer.await.unwrap_or(false)
}

/// The colours of the moving lights, when the art gives any.
type Lights = Option<[[u8; 3]; 2]>;

pub struct App {
    pub window: slint::Weak<MainWindow>,
    pub runtime: Arc<Runtime>,
    pub client: Client,
    /// How much of the AI model for smooth motion is here, in percent, while it is downloaded.
    pub motion_loading: Option<u64>,
    pub store: Store,
    #[cfg_attr(target_os = "android", allow(dead_code))]
    pub data_folder: std::path::PathBuf,
    /// For upscaling, from the next video on.
    pub models: Arc<crate::models::Set>,
    pub sources: Vec<Source>,
    pub tv: bool,
    pub torrents: Arc<Torrents>,

    pub screen: Screen,
    /// The screens Back returns to, the latest last.
    pub trail: Vec<Step>,
    pub dock_focused: bool,
    pub dock_index: usize,
    pub zone: usize,
    pub row: usize,
    pub col: usize,
    pub wheel: (f32, f32),
    /// When the wheel last moved, and whether that swipe has turned a shelf already.
    pub swipe: (Instant, bool),
    /// Counts what the mouse has come to and left, so that a card is chosen only when it stays there.
    pub hovers: u64,

    pub pictures: Pictures,
    /// Loaded pictures that wait to be shown.
    arrived: VecDeque<(Key, Option<art::Picture>)>,
    unpacker: Timer,
    /// Which cards wait for or show a picture.
    pub places: HashMap<Key, Vec<Place>>,
    scenes: VecDeque<(String, art::Scene)>,
    pub scene_shown: String,
    scene_front: bool,
    pub hero_turn: u64,
    pub hero_title: Option<Title>,

    pub catalogs: Vec<(CatalogRequest, Option<Vec<Title>>)>,
    /// How many of them nobody answered for.
    pub unreached: usize,
    pub shelves: Vec<ShelfData>,
    pub home_row: usize,
    pub shelf_scroll: usize,
    pub shelf_cards: Vec<Rc<VecModel<Card>>>,
    pub shelf_model: Rc<VecModel<Shelf>>,
    pub keeping: Keeping,
    /// The start of the shelf after the open one, and which shelf that one is.
    pub next_cards: Rc<VecModel<Card>>,
    /// The wide pictures of the open shelf, and whose they are.
    pub opened: Rc<VecModel<Card>>,
    pub opened_of: Vec<slint::SharedString>,
    /// The button of a page that the focus left to the right.
    pub page_button: usize,
    pub next_of: Option<usize>,
    /// The viewer's own titles in a list beside Home, and which of them was chosen last.
    pub roster: Vec<Item>,
    pub roster_cards: Rc<VecModel<Card>>,
    pub roster_at: usize,
    /// How many columns the wall of tiles has, and the last step on it: where it led, the way back, and where from.
    pub tile_columns: usize,
    pub tile_from: Option<(usize, crate::input::Press, usize)>,
    pub touched: bool,
    // The desktop's own: see `desktop.rs`.
    /// The titles that take turns at the top of Home.
    pub picks: Vec<Title>,
    pub pick: usize,
    pub stage: Timer,
    #[cfg(not(target_os = "android"))]
    pub preview: crate::preview::Preview,
    pub wall: crate::wall::Wall,
    #[cfg(not(target_os = "android"))]
    pub asking: crate::asking::Asking,
    #[cfg(any(windows, target_os = "macos"))]
    pub site: crate::sites::window::Window,
    /// The card that the background follows, and the rest it waits for.
    pub followed: Option<(usize, usize, usize)>,
    pub over: Timer,
    /// Home is scrolled away from the picture at its top.
    pub past_top: bool,
    pub menu: Option<crate::desktop::Menu>,
    pub menu_row: usize,
    /// Whether the TV has something that turns speech into words.
    pub can_listen: bool,
    /// The Latin letters are wanted in a language that has others.
    pub latin_keys: bool,
    /// Start the title of the open page once its episodes are known.
    pub play_when_known: bool,
    /// Counts that put the cursor into the search field, and take it away.
    pub nudges: (i32, i32),
    /// Every card that was drawn, by zone, row and column.
    pub in_view: HashSet<(usize, usize, usize)>,

    pub query: String,
    pub search_turn: u64,
    pub grid: Vec<Item>,
    pub grid_cards: Rc<VecModel<Card>>,
    pub grid_scroll: usize,
    pub library_tab: usize,
    pub picker: crate::picker::Picker,
    pub finding: crate::finding::Finding,
    pub ideas: crate::ideas::Ideas,
    pub calm: crate::immersion::Calm,
    pub arrival: crate::arrival::Arrival,
    /// Home is being opened, so its rows may stand in any order.
    pub home_opens: bool,
    pub cloud: crate::cloud::Cloud,
    /// "Where was I?" lies over the title's page.
    pub recap_open: bool,
    /// The series whose episodes play in no order.
    pub shuffle: Option<crate::shuffle::Shuffle>,
    pub folder: Option<Folder>,
    pub folder_turn: u64,

    known: HashMap<(String, String), Details>,
    /// Titles whose page was already filled with similar titles and photos.
    pub enriched: HashSet<(String, String)>,
    pub title: Title,
    pub details: Option<Details>,
    pub season: usize,
    pub season_scroll: usize,
    pub episodes: Vec<Episode>,
    pub episode_cards: Rc<VecModel<Card>>,
    pub episode_scroll: usize,
    pub cast_cards: Rc<VecModel<Card>>,
    /// The people of the pause scene.
    pub on_screen: crate::onscreen::Shown,
    pub people_cards: Rc<VecModel<Card>>,
    pub cast_scroll: usize,
    pub similar_cards: Rc<VecModel<Card>>,
    pub similar_scroll: usize,
    /// The collections the title is in.
    pub parts: Vec<&'static crate::collections::Folder>,
    pub part_cards: Rc<VecModel<Card>>,
    pub parts_scroll: usize,
    /// The names of what is in a collection, for the top of Home.
    pub peeks: HashMap<&'static str, String>,
    pub actions: Vec<Action>,

    pub sheet: Option<Sheet>,
    /// The next episode's streams, asked for before it is due.
    pub ahead: Ahead,
    pub sheet_turn: u64,
    pub playing: Option<Playing>,
    pub player: Option<crate::player::Player>,
    pub sleep: Option<crate::panels::Sleep>,
    /// The TVs that can play instead of this window.
    #[cfg(not(target_os = "android"))]
    pub screens: crate::cast::Screens,
    /// The languages chosen for the title that plays.
    pub chosen: crate::chosen::Chosen,
    /// Episodes that started by themselves since the last button.
    pub unattended: u32,
    #[cfg(not(target_os = "android"))]
    pub upscaler: crate::upscale::Upscaler,
    #[cfg(not(target_os = "android"))]
    pub screen_watch: crate::screen::Watch,
    pub ticker: Timer,

    pub setup: Option<Setup>,
    pub links: mpsc::Sender<crate::setup::Incoming>,
    pub addon_scroll: usize,
    pub addon_rows: Rc<VecModel<AddonRow>>,
    pub updates: crate::updates::Updates,
    #[cfg(not(target_os = "android"))]
    pub desktop: Option<crate::media_keys::Desktop>,
    /// The size of the window before it became the small player.
    #[cfg(not(target_os = "android"))]
    pub large: Option<slint::PhysicalSize>,
    pub downloads: crate::downloads::Downloads,
    pub download_rows: Rc<VecModel<crate::DownloadRow>>,
    pub section: usize,
    pub settings: Vec<Setting>,
    pub setting_scroll: usize,
    pub theme_scroll: usize,
    /// A dialog with a text field is open.
    pub typing_key: bool,
    pub plugins: crate::plugins::Shown,
    pub usenet: crate::usenet::Shown,
    /// The setting whose key is being typed, and whether in capitals.
    pub key_for: crate::settings::Setting,
    /// The code that leads a phone to the page with the key is open.
    pub key_code: bool,
    /// What the app noted when it last failed goes into a report.
    pub report_crash: bool,
    pub capitals: bool,
    /// Moves the lights and the clock.
    life: Timer,
    born: Instant,
    pub confirm: bool,
    toast_turn: u64,
    pub account: crate::account::Account,
    pub live: crate::channels::Live,
    pub airing: crate::airing::Airing,
    pub calendar: crate::coming::Calendar,
    pub together: crate::together::Together,
    pub people: crate::people::People,
    pub trackers: crate::trackers::Trackers,
    pub resting: crate::resting::Resting,
    pub sounds: crate::sound::Sounds,
    pub music: crate::music::Music,
    pub personal: crate::personal::Personal,
    pub charts: crate::personal::charts::Charts,
}

/// A screen to return to, as it was left.
pub struct Step {
    pub screen: Screen,
    pub zone: usize,
    pub row: usize,
    pub col: usize,
    pub scroll: usize,
    pub title: Option<Title>,
    pub folder: Option<Folder>,
}

pub fn model<T: Clone + 'static>(items: Vec<T>) -> ModelRc<T> {
    ModelRc::new(VecModel::from(items))
}

pub fn texts<S: AsRef<str>>(items: impl IntoIterator<Item = S>) -> ModelRc<SharedString> {
    model(items.into_iter().map(|item| item.as_ref().into()).collect())
}

/// The threads for everything that may take a while. They make way for the one that draws.
fn background() -> std::io::Result<Runtime> {
    let mut threads = tokio::runtime::Builder::new_multi_thread();
    #[cfg(any(target_os = "linux", target_os = "android"))]
    threads.on_thread_start(|| {
        // Here every thread has its own, and begins with that of the thread that started it. Without it they only work
        // at the same pace.
        let _ = rustix::process::setpriority_process(None, 8);
    });
    threads.enable_all().build()
}

pub fn start(window: &MainWindow, platform: Platform) {
    #[cfg(not(target_os = "android"))]
    let mut link = platform.link;
    let runtime = background().expect("the system can start threads");
    let pictures_folder = platform.cache.join("pictures");
    let models_folder = platform.cache.join("translation");
    let tidy = pictures_folder.clone();
    runtime.spawn_blocking(move || pictures::tidy(&tidy));
    let (links, mut incoming) = mpsc::channel::<crate::setup::Incoming>(4);
    runtime.spawn(async move {
        while let Some((link, reply)) = incoming.recv().await {
            post(move |app| {
                let answer = match link.as_str() {
                    crate::backup::SAVE => app.backup_text(false),
                    crate::backup::SAVE_WITH_LINKS => app.backup_text(true),
                    link if link.starts_with(crate::backup::BRING) => {
                        app.bring_backup(&link[crate::backup::BRING.len()..])
                    }
                    _ => return app.install(link, Some(reply)),
                };
                let _ = reply.send(answer);
            });
        }
    });

    let shelf_model = Rc::new(VecModel::default());
    let grid_cards = Rc::new(VecModel::default());
    let episode_cards = Rc::new(VecModel::default());
    let addon_rows = Rc::new(VecModel::default());
    let download_rows = Rc::new(VecModel::default());
    let cast_cards = Rc::new(VecModel::default());
    let people_cards = Rc::new(VecModel::default());
    let similar_cards = Rc::new(VecModel::default());
    let part_cards = Rc::new(VecModel::default());
    let ui = window.global::<Ui>();
    ui.set_tv(platform.tv);
    ui.set_shelves(shelf_model.clone().into());
    let next_cards = Rc::new(VecModel::default());
    ui.set_next_cards(next_cards.clone().into());
    let roster_cards = Rc::new(VecModel::default());
    ui.set_roster(roster_cards.clone().into());
    let opened = Rc::new(VecModel::default());
    ui.set_opened(opened.clone().into());
    ui.set_grid(grid_cards.clone().into());
    ui.set_episodes(episode_cards.clone().into());
    ui.set_downloads(download_rows.clone().into());
    ui.set_addons(addon_rows.clone().into());
    ui.set_cast(cast_cards.clone().into());
    ui.set_player_people(people_cards.clone().into());
    ui.set_similar(similar_cards.clone().into());
    ui.set_parts(part_cards.clone().into());
    ui.set_sections(texts(crate::settings::SECTIONS));

    let client = {
        let _inside = runtime.enter();
        sources::client()
    };
    crate::translation::prepare(client.clone(), runtime.handle().clone(), models_folder);
    crate::usenet::prepare(&platform.cache);
    let app = App {
        window: window.as_weak(),
        client,
        runtime: Arc::new(runtime),
        store: Store::open(&platform.data),
        data_folder: platform.data.clone(),
        models: Arc::new(crate::models::Set::built_in()),
        sources: Vec::new(),
        tv: platform.tv,
        torrents: Arc::new(Torrents::new(platform.cache.join("torrents"))),
        screen: Screen::Splash,
        trail: Vec::new(),
        dock_focused: false,
        dock_index: 0,
        zone: 0,
        row: 0,
        col: 0,
        wheel: (0.0, 0.0),
        swipe: (Instant::now(), false),
        hovers: 0,
        pictures: Pictures::new(pictures_folder, pictures::room(platform.tv)),
        arrived: VecDeque::new(),
        unpacker: Timer::default(),
        places: HashMap::new(),
        scenes: VecDeque::new(),
        scene_shown: String::new(),
        scene_front: false,
        hero_turn: 0,
        hero_title: None,
        catalogs: Vec::new(),
        unreached: 0,
        shelves: Vec::new(),
        home_row: 0,
        shelf_scroll: 0,
        shelf_cards: Vec::new(),
        shelf_model,
        keeping: Keeping::default(),
        next_cards,
        opened,
        opened_of: Vec::new(),
        page_button: crate::home::spotlight::PLAY,
        next_of: None,
        roster: Vec::new(),
        roster_cards,
        roster_at: 0,
        tile_columns: 6,
        tile_from: None,
        touched: false,
        picks: Vec::new(),
        pick: 0,
        stage: Timer::default(),
        #[cfg(not(target_os = "android"))]
        preview: Default::default(),
        wall: Default::default(),
        #[cfg(not(target_os = "android"))]
        asking: crate::asking::Asking::new(platform.tv, &platform.data),
        #[cfg(any(windows, target_os = "macos"))]
        site: Default::default(),
        motion_loading: None,
        followed: None,
        over: Timer::default(),
        past_top: false,
        menu: None,
        menu_row: 0,
        #[cfg(target_os = "android")]
        can_listen: crate::android::can_listen(),
        #[cfg(not(target_os = "android"))]
        can_listen: false,
        latin_keys: false,
        play_when_known: false,
        nudges: (0, 0),
        in_view: HashSet::new(),
        query: String::new(),
        search_turn: 0,
        grid: Vec::new(),
        grid_cards,
        grid_scroll: 0,
        library_tab: 0,
        cloud: Default::default(),
        picker: Default::default(),
        finding: Default::default(),
        ideas: Default::default(),
        calm: Default::default(),
        arrival: Default::default(),
        home_opens: true,
        recap_open: false,
        shuffle: None,
        folder: None,
        folder_turn: 0,
        known: HashMap::new(),
        enriched: HashSet::new(),
        title: Title::default(),
        details: None,
        season: 0,
        season_scroll: 0,
        episodes: Vec::new(),
        episode_cards,
        episode_scroll: 0,
        cast_cards,
        people_cards,
        on_screen: Default::default(),
        cast_scroll: 0,
        similar_cards,
        similar_scroll: 0,
        parts: Vec::new(),
        part_cards,
        parts_scroll: 0,
        peeks: HashMap::new(),
        actions: Vec::new(),
        sheet: None,
        ahead: Ahead::default(),
        sheet_turn: 0,
        playing: None,
        player: None,
        sleep: None,
        #[cfg(not(target_os = "android"))]
        screens: Default::default(),
        chosen: Default::default(),
        unattended: 0,
        #[cfg(not(target_os = "android"))]
        upscaler: crate::upscale::Upscaler::default(),
        #[cfg(not(target_os = "android"))]
        screen_watch: crate::screen::Watch::default(),
        ticker: Timer::default(),
        setup: None,
        links,
        addon_scroll: 0,
        addon_rows,
        updates: crate::updates::Updates::default(),
        #[cfg(not(target_os = "android"))]
        desktop: None,
        #[cfg(not(target_os = "android"))]
        large: None,
        downloads: crate::downloads::Downloads::open(&platform.data),
        download_rows,
        section: 1,
        settings: Vec::new(),
        setting_scroll: 0,
        theme_scroll: 0,
        typing_key: false,
        plugins: crate::plugins::Shown { kept: crate::plugins::Kept::open(&platform.data), ..Default::default() },
        usenet: crate::usenet::Shown { kept: crate::usenet::Kept::open(&platform.data), ..Default::default() },
        key_for: crate::settings::Setting::TmdbKey,
        key_code: false,
        report_crash: false,
        capitals: false,
        life: Timer::default(),
        born: Instant::now(),
        confirm: false,
        toast_turn: 0,
        account: crate::account::Account::default(),
        live: crate::channels::Live::default(),
        airing: Default::default(),
        calendar: crate::coming::Calendar::open(&platform.data),
        together: Default::default(),
        people: crate::people::People::open(&platform.data),
        trackers: Default::default(),
        resting: crate::resting::Resting::new(platform.tv),
        sounds: Default::default(),
        music: crate::music::Music::open(&platform.data),
        personal: crate::personal::Personal::open(&platform.data),
        charts: crate::personal::charts::Charts::open(&platform.data),
    };
    crate::posters::want(app.store.data.settings.rated_posters);
    let (reduce_motion, fullscreen) = (app.store.data.settings.reduce_motion, app.store.data.settings.fullscreen);
    ui.set_reduce_motion(reduce_motion);
    if fullscreen && !platform.tv {
        window.set_full(true);
    }
    APP.with(|slot| *slot.borrow_mut() = Some(app));
    crate::input::connect(window);
    crate::loading::connect(window);
    crate::desktop::connect(window);
    #[cfg(not(target_os = "android"))]
    crate::immersion::frame::connect(window);
    crate::music::connect(window);
    crate::light::connect(window);
    crate::frames::connect(window, &platform.data, platform.tv);
    with(|app| {
        app.wear();
        app.apply_zoom();
        app.apply_language();
        app.apply_light();
        if app.tv {
            app.store.even_films();
        }
        app.live();
        app.scene_of(None, false);
        app.reload_sources();
        // Home asks for these when it opens. Behind the logo they have a head start.
        app.look_ahead();
        app.fill_personal();
        app.fill_charts();
        app.warm_up_home();
        app.renew_plugins();
        app.open_account();
        app.open_trackers();
        app.run_downloads();
        crate::keep::begin(app);
        app.run_offline();
        app.look_for_updates_soon();
        app.look_for_models_soon();
        app.load_motion_model();
        app.watch_reminders();
        app.watch_friends();
        app.watch_for_rest();
        app.apply_immersion();
        app.watch_for_calm();
    });
    crate::sound::prepare();
    #[cfg(not(target_os = "android"))]
    if let Some(link) = link.take() {
        with(|app| app.arrival.taken = true);
        return Timer::single_shot(Duration::from_millis(100), move || {
            with(|app| {
                if crate::sites::Site::of(&link).is_some() {
                    app.open(Screen::Home);
                    app.open_site(&link);
                } else {
                    app.play_link(link);
                }
                app.end_start();
            });
        });
    }
    with(App::open_soon);
}

/// Keeps the position of the video that was playing, and removes a torrent's files.
pub fn finish() {
    let app = APP.with(|app| app.borrow_mut().take());
    if let Some(mut app) = app {
        app.keep_position();
        app.keep_place();
        app.end_scrobble();
        app.player = None;
        #[cfg(not(target_os = "android"))]
        app.end_preview();
        app.music.sound.speaker = None;
        let (torrents, told) = (app.torrents.clone(), app.trackers_done());
        app.runtime.block_on(async move {
            let told = async {
                for done in told {
                    let _ = done.await;
                }
            };
            let both = async { tokio::join!(torrents.stop(), crate::usenet::stop(), told) };
            let _ = tokio::time::timeout(Duration::from_secs(3), both).await;
        });
    }
    crate::writer::finish();
}

impl App {
    pub fn ui<T>(&self, change: impl FnOnce(Ui) -> T) -> Option<T> {
        self.window.upgrade().map(|window| change(window.global::<Ui>()))
    }

    pub fn spawn(&self, task: impl Future<Output = ()> + Send + 'static) -> JoinHandle<()> {
        self.runtime.spawn(task)
    }

    pub fn toast(&mut self, text: &str) {
        self.toast_turn += 1;
        let turn = self.toast_turn;
        self.ui(|ui| ui.set_toast(text.into()));
        self.spawn(async move {
            tokio::time::sleep(Duration::from_millis(3200)).await;
            post(move |app| {
                if app.toast_turn == turn {
                    app.ui(|ui| ui.set_toast("".into()));
                }
            });
        });
    }

    // Screens and focus

    /// Opens a screen from the navigation, where Back has nowhere else to go.
    pub fn open_root(&mut self, screen: Screen) {
        self.close_recap();
        if self.sheet.is_some() {
            self.close_sheet();
        }
        self.trail.clear();
        self.reset_music();
        if !self.tv && screen != Screen::Search {
            self.leave_search_field();
            self.query.clear();
            self.ui(|ui| ui.set_query("".into()));
        }
        self.open(screen);
    }

    /// Remembers this screen, so Back returns to it.
    pub fn leave_a_step(&mut self) {
        let details = self.screen == Screen::Details;
        self.trail.push(Step {
            screen: self.screen,
            zone: self.zone,
            row: self.row,
            col: self.col,
            scroll: self.grid_scroll,
            title: details.then(|| self.title.clone()),
            folder: if self.screen == Screen::Folder { self.folder.take() } else { None },
        });
    }

    /// Returns to the screen before this one.
    pub fn step_back(&mut self) {
        self.close_recap();
        let Some(step) = self.trail.pop() else { return self.open(Screen::Home) };
        self.hero_title = None;
        if let Some(title) = step.title {
            return self.show_title(title);
        }
        if let Some(folder) = step.folder {
            self.show_folder(folder);
        } else {
            self.open(step.screen);
        }
        let in_grid = step.zone != 1 || step.row * self.columns() + step.col < self.grid.len();
        if matches!(step.screen, Screen::Search | Screen::Library | Screen::Folder) && in_grid {
            (self.zone, self.row, self.col) = (step.zone, step.row, step.col);
            self.grid_scroll = if self.grid.is_empty() { 0 } else { step.scroll };
            let scroll = self.grid_scroll as i32;
            self.ui(|ui| ui.set_grid_scroll(scroll));
        } else if self.is_stage() {
            // On its card or its button again, whichever it was left from.
            self.zone = step.zone;
        } else if step.zone == LIST && self.enter_roster() {
            // Its place in the list is kept.
        } else if screen_keeps_row(step.screen) {
            (self.zone, self.row, self.col) = (step.zone, step.row, step.col);
        }
        self.show_focus();
    }

    pub fn open(&mut self, screen: Screen) {
        if self.menu.is_some() {
            self.menu_pick(None);
        }
        if screen != Screen::Account {
            self.stop_tracker_sign_in();
        }
        #[cfg(not(target_os = "android"))]
        self.end_wall();
        #[cfg(any(windows, target_os = "macos"))]
        self.end_site();
        self.screen = screen;
        self.dock_focused = false;
        (self.zone, self.row, self.col) = (0, 0, 0);
        self.confirm = false;
        self.play_when_known = false;
        if screen != Screen::Addons {
            self.setup = None;
        }
        if let Some(index) = crate::input::DOCK.iter().position(|known| *known == screen) {
            self.dock_index = index;
            self.ui(|ui| ui.set_dock_screen(index as i32));
        }
        match screen {
            Screen::Home => {
                self.home_opens = true;
                self.show_home();
            }
            Screen::Search => self.show_search(),
            Screen::Library => {
                // The arrows start at the page that is open.
                self.col = self.library_tab;
                self.show_library();
            }
            Screen::Live => self.show_live(),
            #[cfg(not(target_os = "android"))]
            Screen::Wall => self.show_wall(),
            Screen::Music => self.show_music(),
            Screen::Song => self.show_now_playing(),
            Screen::Addons => self.show_addons(),
            Screen::Downloads => self.show_downloads(),
            Screen::Settings => self.show_settings(),
            Screen::Themes => self.show_themes(),
            Screen::Account => self.show_account(),
            Screen::Who => self.show_who(),
            Screen::Party => self.show_party(),
            Screen::Friends => self.show_friends(),
            Screen::Welcome => self.scene_of(None, false),
            _ => {}
        }
        // Showing one can lead on to another.
        let screen = self.screen;
        self.ui(|ui| ui.set_screen(screen));
        self.show_focus();
    }

    /// Whether a video takes the whole screen.
    pub fn plays_video(&self) -> bool {
        matches!(self.screen, Screen::Player | Screen::Wall | Screen::Site)
    }

    /// Starts or stops what moves by itself: the lights behind the screens, and the clock.
    pub fn live(&mut self) {
        let settings = &self.store.data.settings;
        let resting = self.ui(|ui| ui.get_resting()).unwrap_or(false);
        let alive = crate::settings::moving(settings) && !self.plays_video() && !resting;
        let clock = settings.clock && !self.plays_video();
        let tell = move |app: &App| {
            if crate::pace::now() == crate::pace::Pace::Still {
                return;
            }
            let time = if clock { crate::clock::now() } else { String::new() };
            let drift = app.born.elapsed().as_secs_f32();
            app.ui(|ui| {
                if ui.get_clock() != time.as_str() {
                    ui.set_clock(time.into());
                }
                if alive {
                    ui.set_drift(drift);
                }
            });
            // On a slow card nothing else asks for the wallpaper's next frame.
            app.greet();
            if let Some(window) = app.window.upgrade().filter(|_| alive) {
                crate::wallpaper::ask_frame(&window);
            }
        };
        tell(self);
        self.ui(|ui| ui.set_alive(alive));
        let pause = if alive { Duration::from_millis(33) } else { Duration::from_secs(5) };
        if alive || clock {
            self.life.start(TimerMode::Repeated, pause, move || with(|app| tell(app)));
        } else {
            self.life.stop();
        }
    }

    /// The light that is wanted, as far as the graphics card can bear it.
    pub fn apply_light(&self) {
        let (settings, effort) = (&self.store.data.settings, crate::effort::now());
        #[cfg(target_os = "android")]
        if crate::effort::is_halved() {
            crate::android::quicken(false);
        }
        let (rays, bounce) = (settings.rays && effort.rays, settings.bounce && effort.bounce);
        self.ui(|ui| {
            ui.set_rays(rays);
            ui.set_bounce(bounce);
            ui.set_at_once(crate::effort::is_slow());
        });
    }

    /// Tells the screens where the focus is, and loads the pictures around it.
    pub fn show_focus(&mut self) {
        let typing = !self.tv
            && !self.dock_focused
            && ((self.screen == Screen::Addons && self.zone == 1 && self.col == 0)
                || (matches!(self.screen, Screen::Party | Screen::Friends) && self.zone == 2)
                || (self.typing_key && self.screen != Screen::Who));
        let back = !self.trail.is_empty() || self.can_page_back();
        if self.screen == Screen::Who {
            self.follow_person();
        }
        self.ui(|ui| {
            ui.set_can_go_back(back);
            ui.set_dock_focused(self.dock_focused);
            ui.set_dock_index(self.dock_index as i32);
            ui.set_zone(self.zone as i32);
            ui.set_row(self.row as i32);
            ui.set_col(self.col as i32);
            ui.set_typing(typing);
        });
        if self.ui(|ui| ui.get_by_keys()).unwrap_or(false) && !self.dock_focused {
            self.follow(self.zone, self.row, self.col);
        }
        self.load_visible();
    }

    /// How many cards with this width fit beside each other, in design units.
    pub fn fit(&self, left: f32, step: f32) -> usize {
        (((self.width() - left - 24.0) / step) as usize).max(1)
    }

    // The cards of a row on the TV's page of a title and the gap between them, as in `details.slint`.

    pub fn episodes_fit(&self) -> usize {
        self.fit(72.0, 268.0 + 20.0)
    }

    pub fn cast_fit(&self) -> usize {
        self.fit(72.0, 116.0 + 26.0)
    }

    pub fn similar_fit(&self) -> usize {
        self.fit(72.0, 148.0 + 20.0)
    }

    /// The window's width in design units.
    pub fn width(&self) -> f32 {
        self.ui(|ui| ui.get_win_w() / ui.get_u().max(0.1)).unwrap_or(1440.0)
    }

    pub fn height(&self) -> f32 {
        self.ui(|ui| ui.get_win_h() / ui.get_u().max(0.1)).unwrap_or(810.0)
    }
}

/// Screens whose focus is worth restoring, besides the ones with a grid.
fn screen_keeps_row(screen: Screen) -> bool {
    matches!(screen, Screen::Settings | Screen::Addons | Screen::Downloads | Screen::Friends | Screen::Music)
}

pub fn qr(link: &str) -> Image {
    let Ok(code) = qrcode::QrCode::new(link) else { return Image::default() };
    let size = code.width() as u32;
    let mut picture = art::Backdrop::new(size, size);
    for (pixel, colour) in picture.make_mut_slice().iter_mut().zip(code.to_colors()) {
        let light = colour.select(0u8, 255);
        *pixel = slint::Rgb8Pixel::new(light, light, light);
    }
    Image::from_rgb8(picture)
}

/// The app in a window, with a folder of its own.
#[cfg(test)]
pub fn open_for_test() -> (MainWindow, tempfile::TempDir) {
    let folder = tempfile::tempdir().unwrap();
    let window = MainWindow::new().unwrap();
    let data = folder.path().to_path_buf();
    start(&window, Platform { tv: false, cache: data.join("cache"), data, link: None });
    (window, folder)
}
