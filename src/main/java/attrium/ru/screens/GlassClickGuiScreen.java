package attrium.ru.screens;

import attrium.ru.utils.render.RenderSafeGuard;
import java.util.zip.GZIPOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.Base64;
import java.nio.file.StandardCopyOption;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import attrium.ru.manager.BindModeManager;
import attrium.ru.auth.AuthService;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;
import java.nio.file.Path;
import java.util.stream.Stream;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import org.lwjgl.glfw.GLFWMouseButtonCallback;
import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.GsonBuilder;
import com.google.gson.Gson;
import org.lwjgl.glfw.GLFWCharCallback;
import org.lwjgl.glfw.GLFWKeyCallback;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import attrium.ru.api.module.Module;
import attrium.ru.manager.FreelookManager;
import attrium.ru.manager.FriendManager;
import attrium.ru.api.module.impl.visual.HudModule;
import attrium.ru.manager.AutoUpdater;
import attrium.ru.manager.CleanStateManager;
import attrium.ru.manager.ClientThemeManager;
import attrium.ru.manager.HudManager;
import attrium.ru.utils.render.AnimationUtil;
import attrium.ru.manager.FriendManager.FriendRecord;
import attrium.ru.api.module.ModuleCategory;
import attrium.ru.api.module.impl.combat.AutoPearlCatch;
import attrium.ru.api.module.impl.combat.MaceTarget;
import attrium.ru.api.module.impl.combat.SilentAura;
import attrium.ru.api.module.impl.movement.ElytraTarget;
import attrium.ru.api.module.impl.movement.LungeHelper;
import attrium.ru.api.settings.Setting;
import attrium.ru.api.settings.impl.BooleanSetting;
import attrium.ru.api.settings.impl.ModeSetting;
import attrium.ru.api.settings.impl.MultiModeSetting;
import attrium.ru.api.settings.impl.NumberSetting;
import attrium.ru.api.settings.impl.RangeSetting;
import attrium.ru.api.settings.impl.StringSetting;
import attrium.ru.utils.sound.SoundUtil;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Attrium ClickGUI: Isolated Regular Nunito Typography (`nunito_regular.ttf`),
 * Action-Macro AutoLunge Support (Hides ON/OFF Toggle Pill, Keybind-Only Trigger),
 * Type-Safe Keybinds, World-Join Null Guards, and Tactile UI Volume Mixer.
 */
public class GlassClickGuiScreen extends Screen {
    private static GlassClickGuiScreen instance;

    // =========================================================================
    // Premium Outline-Free Glassmorphism Palette
    // =========================================================================
    public static final int COLOR_WINDOW_BG = 0xD9101218;           // Main 16px rounded window background
    private static final int COLOR_SCREEN_BACKDROP = 0x6007080C;
    // [ATTRIUM-COMPLETE-GUI-POLISH-V3]
    private static final int COLOR_TOP_NAV_BG = 0xCC11141C;
    private static final int COLOR_TOP_NAV_ACTIVE_PILL = 0x38FFFFFF;

    private static final int COLOR_SEARCH_BG = 0xC811141C;
    private static final int COLOR_SEARCH_BG_FOCUSED = 0xE6151924;

    // Category Pills: Solid White active w/ dark text; Transparent inactive w/ white text
    private static final int COLOR_PILL_ACTIVE_BG = 0xFFFFFFFF;
    private static final int COLOR_PILL_ACTIVE_TEXT = 0xFF11131A;
    private static final int COLOR_PILL_INACTIVE_BG = 0x00191C26;
    private static final int COLOR_PILL_INACTIVE_HOVER = 0x2EFFFFFF;

    // Module Rows: Transparent unless hovered; subtle dark 6px rounded rect on hover
    private static final int COLOR_ROW_EVEN_BG = 0x00151720;
    private static final int COLOR_ROW_ODD_BG = 0x00181B26;
    private static final int COLOR_ROW_IDLE_BG = 0x99161922;
    private static final int COLOR_ROW_HOVER_BG = 0xCC1E2330;
    private static final int COLOR_ACCENT_CYAN = 0xFF00E5FF;
    private static final int COLOR_TEXT_OFF_SLATE = 0xFF9CA3AF;
    private static final int COLOR_TEXT_DESC_PREMIUM = 0xFF94A3B8;
    private static final int COLOR_ICON_BOX_BG = 0xE0181B26;
    private static final int COLOR_ICON_BOX_HOVER_BG = 0xEE232738;
    private static final int COLOR_DRAWER_BG = 0xD90E1118;

    public static final int COLOR_TEXT_BRIGHT_WHITE = 0xFFFFFFFF;   // Module Names & Category Tabs (0xFFFFFF)
    public static final int COLOR_TEXT_DIMMED_GRAY = 0xFFAAAAAA;    // Module Descriptions & Bind Text (0xAAAAAA)

    private static final int COLOR_BIND_BG = 0x22FFFFFF;
    private static final int COLOR_BIND_BG_HOVER = 0x36FFFFFF;
    private static final int COLOR_BIND_LISTENING = 0xFF4E4C78;

    // iOS Pill Toggle (24x12, Radius 6): Gray to Accent/White track with solid white circle knob
    private static final int COLOR_TOGGLE_ON_BG = 0xFF00E5FF;
    private static final int COLOR_TOGGLE_OFF_BG = 0xFF2B3140;
    private static final int COLOR_TOGGLE_KNOB_ON = 0xFFFFFFFF;
    private static final int COLOR_TOGGLE_KNOB_OFF = 0xFFFFFFFF;

    // =========================================================================
    // Layout & Radius Constants
    // =========================================================================
    private static final int WINDOW_CORNER_RADIUS = 14;             // 16px Main Container Radius
    private static final int SEARCH_BAR_RADIUS = 10;                // 10px Search Bar Radius
    private static final int CATEGORY_PILL_RADIUS = 10;             // Full Pill Radius for Categories
    private static final int ICON_BOX_RADIUS = 8;                   // 8px Module Icon Square Radius
    private static final int ROW_AND_SEARCH_RADIUS = 8;             // 6px Hovered Row Radius
    private static final int TOGGLE_PILL_WIDTH = 24;                // 24px iOS Pill Switch Width
    private static final int TOGGLE_PILL_HEIGHT = 12;               // 12px iOS Pill Switch Height
    private static final int TOGGLE_PILL_RADIUS = 6;                // 6px iOS Pill Switch Radius
    private static final int MAX_PRECOMPUTED_RADIUS = 20;

    private static final int BASE_WINDOW_WIDTH = 600;
    private static final int BASE_WINDOW_HEIGHT = 390;
    private static final int HEADER_HEIGHT = 76;
    private static final int ROW_HEIGHT = 44;
    private static final int ROW_GAP = 4;                           // Flush module rows (0px gap)
    private static final int SETTING_ROW_HEIGHT = 26;
    private static final int LIST_SIDE_PADDING = 18;

    private static final String[] TOP_TABS = new String[]{
            "Modules", "Configs", "HUD", "Friends", "Client"
    };

    private static final String[] CATEGORY_PILLS = new String[]{
            "All", "Combat", "Movement", "Render", "Player", "Misc"
    };

    // =========================================================================
    // Pre-Computed Sub-Pixel Anti-Aliased Corner Tables (Radii 1..14)
    // =========================================================================
    private static final int[][] AA_SOLID_INSET = new int[MAX_PRECOMPUTED_RADIUS + 1][MAX_PRECOMPUTED_RADIUS];
    private static final float[][] AA_EDGE_COVERAGE = new float[MAX_PRECOMPUTED_RADIUS + 1][MAX_PRECOMPUTED_RADIUS];

    static {
        for (int r = 2; r <= MAX_PRECOMPUTED_RADIUS; r++) {
            for (int dy = 0; dy < r; dy++) {
                double yCenter = (r - 0.5D) - dy;
                double exactSpan = Math.sqrt(Math.max(0.0D, (double) (r * r) - yCenter * yCenter));
                double exactInset = (double) r - exactSpan;
                int solidInset = (int) Math.ceil(exactInset);
                float edgeAlpha = (float) Mth.clamp(1.0D - (exactInset - Math.floor(exactInset)), 0.15D, 0.95D);
                AA_SOLID_INSET[r][dy] = Math.max(0, solidInset);
                AA_EDGE_COVERAGE[r][dy] = edgeAlpha;
            }
        }
    }

    // =========================================================================
    // Strictly Isolated Nunito Regular Font Style (No Bold Style!)
    // =========================================================================
    private static Style nunitoRegularStyle = Style.EMPTY;
    private static Style nunitoBoldStyle = Style.EMPTY;
    private static boolean nunitoStylesInitialized = false;

    // =========================================================================
    // Pre-Allocated 2-Pass Batch Queues (Pass 1: Anti-Aliased Rounded Quads -> Pass 2: Nunito Text)
    // =========================================================================
    private static final int MAX_BATCHED_QUADS = 12288;
    private static final int MAX_BATCHED_TEXTS = 1024;

    private final int[] bgQuadQueue = new int[MAX_BATCHED_QUADS * 5];
    private int bgQuadCount = 0;

    private final Component[] textComponentQueue = new Component[MAX_BATCHED_TEXTS];
    private final int[] textCoordsAndColorQueue = new int[MAX_BATCHED_TEXTS * 3];
    private int textQueueCount = 0;

    // =========================================================================
    // Cached Reflection & Chained GLFW Input Handles
    // =========================================================================
    private static Field cachedModuleKeyField = null;
    private static Method cachedModuleGetKeyMethod = null;
    private static Method cachedModuleSetKeyMethod = null;
    private static boolean moduleKeyReflectionInitialized = false;

    private static long hookedWindowHandle = 0L;
    private static GLFWKeyCallback prevKeyCallback = null;
    private static GLFWCharCallback prevCharCallback = null;
    private GLFWMouseButtonCallback prevMouseButtonCallback;
    private volatile boolean pendingLeftClickFromCallback = false;
    private volatile boolean pendingRightClickFromCallback = false;
    private static final Gson CONFIG_GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Object CONFIG_IO_LOCK = new Object();
    private static volatile boolean configLoadedOnce = false;
    private static volatile boolean shutdownHookRegistered = false;
    private static final java.util.Map<String, Integer> PERSISTENT_MODULE_BINDS = new java.util.concurrent.ConcurrentHashMap<>();
    private char lastKeyAppendedChar = 0;
    private long lastKeyAppendTimeNs = 0L;

    // =========================================================================
    // Dirty-Flag Cached Structures
    // =========================================================================
    private static final class CachedSettingEntry {
        final Setting<?> setting;
        final String name;
        final Component nameComponent;
        final int type; // 0 = Boolean, 1 = Number, 2 = Mode, 3 = MultiMode
        final double step;
        final String[] modeOptions;
        final Component[] modeOptionComponents;
        final int[] modePillWidths;

        int cachedNameWidth = 0;
        boolean visible = true;
        float toggleAnim = 0.0F;

        double lastCachedNumberValue = Double.NaN;
        double lastCachedRangeLow = Double.NaN;
        double lastCachedRangeHigh = Double.NaN;
        String cachedFormattedValue = "";
        Component cachedValueComponent = Component.empty();
        int cachedValueTextWidth = 0;

        CachedSettingEntry(
                Setting<?> setting,
                String name,
                int type,
                double step,
                String[] modeOptions
        ) {
            this.setting = setting;
            this.name = (name != null && !name.isEmpty()) ? name : "Setting";
            this.nameComponent = Component.literal(this.name).withStyle(nunitoRegularStyle);
            this.type = type;
            this.step = step > 0.0D ? step : 0.1D;
            this.modeOptions = modeOptions != null ? modeOptions : new String[0];
            this.modeOptionComponents = new Component[this.modeOptions.length];
            for (int i = 0; i < this.modeOptions.length; i++) {
                String opt = this.modeOptions[i] != null ? this.modeOptions[i] : "";
                this.modeOptionComponents[i] = Component.literal(opt).withStyle(nunitoRegularStyle);
            }
            this.modePillWidths = new int[this.modeOptions.length];
            if (type == 0 && setting instanceof BooleanSetting bs) {
                Object raw = ((Setting<?>) bs).getValue();
                this.toggleAnim = (raw instanceof Boolean b && b) ? 1.0F : 0.0F;
            }
        }
    }

    private static final class CachedModuleRow {
        final Module module;
        final String name;
        final String nameLower;
        final String description;
        final String descriptionLower;
        final Component nunitoTitle;
        final Component nunitoRegularDesc;
        final int categoryPillIndex;
        final CachedSettingEntry[] settings;

        boolean expanded = false;
        boolean wasHoveredLastFrame = false;
        float hoverAnim = 0.0F;
        float expandAnim = 0.0F;
        float animatedDrawerHeight = 0.0F;
        float toggleAnim = 0.0F;
        float bindHoverAnim = 0.0F;

        int cachedYOffset = 0;
        int cachedColX = 0;
        int cachedColW = 0;
        int cachedTotalHeight = ROW_HEIGHT;
        int cachedVisibleSettingCount = 0;

        int boundKey = -1;
        boolean wasKeyDownInGame = false;
        long lastBindTriggerMs = 0L;

        String cachedBindText = "NONE";
        Component cachedBindComponent = Component.literal("NONE");
        int cachedBindTextWidth = 24;
        int cachedBindPillWidth = 34;
        int lastObservedKey = Integer.MIN_VALUE;

        CachedModuleRow(
                Module module,
                String name,
                String description,
                int categoryPillIndex,
                CachedSettingEntry[] settings,
                int initialKey
        ) {
            this.module = module;
            this.name = (name != null && !name.isEmpty()) ? name : "Module";
            this.nameLower = this.name.toLowerCase(Locale.ROOT);
            this.description = resolvePremiumDescription(this.name, description);
            this.descriptionLower = this.description.toLowerCase(Locale.ROOT);
            this.nunitoTitle = Component.literal(this.name).withStyle(nunitoRegularStyle);
            this.nunitoRegularDesc = Component.literal(this.description).withStyle(nunitoRegularStyle);
            this.categoryPillIndex = categoryPillIndex;
            this.settings = settings != null ? settings : new CachedSettingEntry[0];
            this.toggleAnim = module.isEnabled() ? 1.0F : 0.0F;
            this.boundKey = (initialKey == 0 || initialKey == GLFW.GLFW_KEY_UNKNOWN) ? -1 : initialKey;
            this.cachedBindComponent = Component.literal("NONE").withStyle(nunitoRegularStyle);
        }
    }

    private CachedModuleRow[] allModuleRows = new CachedModuleRow[0];
    private CachedModuleRow[] filteredRows = new CachedModuleRow[0];
    private int filteredRowCount = 0;
    private boolean moduleRegistryInitialized = false;

    private CachedSettingEntry clientTabUiVolumeEntry;

    private boolean windowGeometryDirty = true;
    private boolean stringWidthsDirty = true;
    private boolean filterDirty = true;
    private boolean layoutDirty = true;

    private int lastScreenWidth = -1;
    private int lastScreenHeight = -1;
    private float lastAppliedGuiScale = -1.0F;

    private int activeTopTabIndex = 0;
    private int activeCategoryIndex = 0;
    private int navContainerX, navContainerY, navContainerW, navContainerH;
    private final int[] topTabX = new int[TOP_TABS.length];
    private final int[] topTabW = new int[TOP_TABS.length];
    private final int[] topTabTextX = new int[TOP_TABS.length];
    private final float[] topTabHoverAnim = new float[TOP_TABS.length];
    private final Component[] topTabComponents = new Component[TOP_TABS.length];

    private final int[] categoryPillX = new int[CATEGORY_PILLS.length];
    private final int[] categoryPillW = new int[CATEGORY_PILLS.length];
    private final int[] categoryPillTextX = new int[CATEGORY_PILLS.length];
    private final float[] categoryPillHoverAnim = new float[CATEGORY_PILLS.length];
    private final Component[] categoryPillComponents = new Component[CATEGORY_PILLS.length];

    private boolean searchFocused = false;
    private String searchQuery = "";
    private String searchQueryLower = "";
    private Component cachedSearchDisplayComponent = Component.literal("Search");
    private String lastRenderedSearchString = "";
    private float searchFocusAnim = 0.0F;
    private final Component[] cachedSecondaryTabComponents = new Component[TOP_TABS.length];
    private final int[] cachedSecondaryTabMessageWidths = new int[TOP_TABS.length];

    private Component chevronCollapsedComponent;
    private Component chevronExpandedComponent;
    private Component bindDotsComponent;
    private Component clearXComponent;
    private Component backspaceLtComponent;
    private Component slashComponent;
    private Component clientAudioHeaderComponent;

    private float scrollOffset = 0.0F;
    private float targetScrollOffset = 0.0F;
    private float maxScrollOffset = 0.0F;
    private int totalContentHeight = 0;
    private boolean draggingScrollbar = false;
    private float scrollbarDragStartMouseY = 0.0F;
    private float scrollbarDragStartOffset = 0.0F;

    private CachedModuleRow bindingRow = null;
    private boolean waitingForBindRelease = false;
    private CachedSettingEntry activeDraggingSliderEntry = null;
    private int activeSliderTrackX = 0;
    private int activeSliderTrackW = 1;
    private CachedSettingEntry activeDraggingRangeEntry = null;
    private int activeDraggingRangeThumb = -1;
    private int activeRangeTrackX = 0;
    private int activeRangeTrackW = 1;

    private boolean wasLeftMouseDown = false;
    // [ATTRIUM-MASTER-GUI-FIXED]
    private boolean touchDragActive = false;
    private boolean touchDragScrolled = false;
    private int touchDragStartY = 0;
    private int touchDragLastY = 0;
    private long lastClickTime = 0L;
    private float topTabIndicatorX = -1.0F;
    private float topTabIndicatorW = 0.0F;
    private float catPillIndicatorX = -1.0F;
    private float catPillIndicatorW = 0.0F;
    private float scrollbarFadeAnim = 0.0F;
    private long lastScrollActivityMs = 0L;
    private Component emptySearchComponent = null;
    private float clientTabOpenTime = 0.0F;
    private float hudTabOpenTime = 0.0F;
    private int hudResetBtnX, hudResetBtnY, hudResetBtnW, hudResetBtnH;
    private Component hudHeaderTitleComp = null;
    private Component hudEditLayoutComp = null;
    private Component hudResetAllComp = null;
    private Component hudMovePillComp = null;
    private int hudCachedActiveCount = -1;
    private int hudCachedTotalCount = -1;
    private Component hudCountPillComp = null;
    private int lastObservedTopTab = -1;
    private final float[] swatchRingAnim = new float[]{1.0F, 0.0F, 0.0F, 0.0F};
    private float bgDimToggleAnim = 1.0F;
    private float floatingBtnToggleAnim = 0.0F;
    private float uiSoundsToggleAnim = 1.0F;
    private float guiScalePillX = -1.0F;
    private float guiScalePillW = 0.0F;
    private boolean listeningForGuiKeybind = false;
    private boolean listeningForPanicKeybind = false;
    private float restoreRePressToggleAnim = 1.0F;
    private int bentoCachedPanicKey = Integer.MIN_VALUE;
    private Component bentoCleanStateComp = null;
    private Component bentoPanicKeyLabelComp = null;
    private Component bentoPanicKeyValComp = null;
    private Component bentoRestoreLabelComp = null;
    private static boolean wasClickGuiKeyDownInGame = false;
    private static long lastClickGuiToggleMs = 0L;
    private boolean draggingPanelOpacitySlider = false;
    private boolean draggingFloatingSizeSlider = false;
    private int clientOpacitySliderX = 0;
    private int clientOpacitySliderW = 1;
    private int clientFloatSizeSliderX = 0;
    private int clientFloatSizeSliderW = 1;
    private Component bentoBrandComp = null;
    private Component bentoVerComp = null;
    private String bentoCachedConfigStr = "";
    private Component bentoActiveCfgComp = null;
    private Component bentoOpenFolderComp = null;
    private Component bentoResetLayoutComp = null;
    private Component bentoAppearanceTitleComp = null;
    private Component bentoAccentLabelComp = null;
    private Component bentoOpacityLabelComp = null;
    private int bentoCachedOpacityPct = -1;
    private Component bentoOpacityValComp = null;
    private Component bentoBgDimLabelComp = null;
    private Component bentoControlsTitleComp = null;
    private Component bentoScaleLabelComp = null;
    private final Component[] bentoScaleOptComps = new Component[4];
    private Component bentoKeybindLabelComp = null;
    private int bentoCachedGuiKey = -999;
    private Component bentoGuiKeyValComp = null;
    private Component bentoGuiKeyListenComp = null;
    private Component bentoFloatingLabelComp = null;
    private int bentoCachedFloatSize = -1;
    private Component bentoFloatSizeValComp = null;
    private Component bentoSoundsLabelComp = null;
    private boolean wasRightMouseDown = false;
    private long lastFrameTimeNs = 0L;

    private int winX, winY, winW, winH;
    private int listLeft, listTop, listRight, listBottom, listHeight, rowWidth;
    private int searchBoxX, searchBoxY, searchBoxW, searchBoxH;
    private int searchClearBtnX, searchBackspaceBtnX, searchBtnY, searchSlashBadgeX;

    // Friends Tab State (Index 3 — Replaced "Theme" Tab)
    private boolean friendInputFocused = false;
    private CachedSettingEntry activeStringSettingEntry = null;
    private String friendInputText = "";


    // HUD Tab & Layout Editor State (activeTopTabIndex == 2)
    private float hudScrollOffset = 0.0F;
    private float hudTargetScrollOffset = 0.0F;
    private float hudMaxScrollOffset = 0.0F;
    private int hudEditLayoutBtnX, hudEditLayoutBtnY, hudEditLayoutBtnW, hudEditLayoutBtnH;
    private int hudDraggingWidgetIndex = -1;
    private int hudDraggingSliderType = -1; // 0 = Background Opacity, 1 = Scale
    private int hudDraggingTrackX = 0;
    private int hudDraggingTrackW = 0;

    // Updater Tab State (activeTopTabIndex == 5)
    private static final class WrappedReleaseCard {
        final Component tagComp;
        final Component titleComp;
        final Component dateComp;
        final List<Component> wrappedLines;
        final int cardHeight;

        WrappedReleaseCard(Component tagComp, Component titleComp, Component dateComp, List<Component> wrappedLines, int cardHeight) {
            this.tagComp = tagComp;
            this.titleComp = titleComp;
            this.dateComp = dateComp;
            this.wrappedLines = wrappedLines;
            this.cardHeight = cardHeight;
        }
    }
    private float updaterTabOpenTime = 0.0F;
    private float updaterScrollOffset = 0.0F;
    private float updaterTargetScrollOffset = 0.0F;
    private float updaterMaxScrollOffset = 0.0F;
    private int updaterActionBtnX = 0, updaterActionBtnY = 0, updaterActionBtnW = 0, updaterActionBtnH = 0;
    private int updaterRefreshBtnX = 0, updaterRefreshBtnY = 0, updaterRefreshBtnW = 0, updaterRefreshBtnH = 0;
    private List<AutoUpdater.ReleaseNoteEntry> cachedUpdaterReleasesRef = null;
    private int lastUpdaterWrapWidth = -1;
    private final List<WrappedReleaseCard> cachedWrappedReleaseCards = new ArrayList<>(3);
    private Component updaterHeaderTitleComp = null;
    private Component updaterWhatsNewComp = null;
    private Component updaterRefreshComp = null;

    // Configs Tab State (activeTopTabIndex == 1)
    private String configInputText = "";
    private boolean configInputFocused = false;
    private String lastRenderedConfigInputString = "";
    private Component cachedConfigInputComponent = Component.empty();
    private int configInputBoxX = 0, configInputBoxY = 0, configInputBoxW = 0, configInputBoxH = 0;
    private int configSaveBtnX = 0, configSaveBtnY = 0, configSaveBtnW = 0, configSaveBtnH = 0;
    private int configReloadBtnX = 0, configReloadBtnY = 0, configReloadBtnW = 0, configReloadBtnH = 0;
    private int configImportBtnX, configImportBtnY, configImportBtnW, configImportBtnH;
    private float configScrollOffset = 0.0F;
    private float configTargetScrollOffset = 0.0F;
    private float configMaxScrollOffset = 0.0F;
    private String activeConfigName = "default";
    private String configStatusMessage = "";
    private long configStatusExpireMs = 0L;
    private final List<String> cachedConfigNames = new ArrayList<>();
    private long lastConfigListRefreshMs = 0L;
    private Component cachedFriendInputComponent = Component.literal("Enter username...");
    private String lastRenderedFriendInputString = "";
    private boolean listeningForFriendBind = false;
    private float friendScrollOffset = 0.0F;
    private float friendTargetScrollOffset = 0.0F;
    private float friendMaxScrollOffset = 0.0F;
    private int friendInputBoxX, friendInputBoxY, friendInputBoxW, friendInputBoxH;
    private int friendAddBtnX, friendAddBtnY, friendAddBtnW, friendAddBtnH;
    private int friendBindBtnX, friendBindBtnY, friendBindBtnW, friendBindBtnH;

    public GlassClickGuiScreen() {
        super(Component.literal("ClickGUI"));
        instance = this;
        initIsolatedNunitoStylesOnce();
        this.clientTabUiVolumeEntry = new CachedSettingEntry(
                SoundUtil.UI_VOLUME_SETTING,
                "UI Volume",
                1,
                0.05D,
                new String[0]
        );
    }

    public static GlassClickGuiScreen getInstance() {
        if (instance == null) {
            instance = new GlassClickGuiScreen();
        }
        return instance;
    }

    private static void ensureShutdownHookRegistered() {
        if (shutdownHookRegistered) {
            return;
        }
        shutdownHookRegistered = true;
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    GlassClickGuiScreen g = instance;
                    if (g != null && g.allModuleRows != null && g.allModuleRows.length > 0) {
                        g.saveConfigNow();
                    }
                } catch (Throwable ignored) {
                }
            }, "Attrium-Config-Save"));
        } catch (Throwable ignored) {
        }
    }

    public static void openClickGuiFromBind(Minecraft mc) {
        if (!AuthService.isAuthorized()) { return; }
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastClickGuiToggleMs < 180L) {
            return;
        }
        lastClickGuiToggleMs = now;
        wasClickGuiKeyDownInGame = true;
        GlassClickGuiScreen gui = getInstance();
        mc.setScreen(gui);
    }

    private void syncClickGuiKeyToBindings(int key) {
        int normalized = (key < -1 || (key >= GLFW.GLFW_KEY_SPACE && key <= GLFW.GLFW_KEY_LAST))
                ? key : GLFW.GLFW_KEY_RIGHT_SHIFT;
        if (allModuleRows != null) {
            for (int i = 0; i < allModuleRows.length; i++) {
                CachedModuleRow row = allModuleRows[i];
                if (row != null && ("ClickGUI".equalsIgnoreCase(row.name) || "ClickGui".equalsIgnoreCase(row.name))) {
                    // Keep legacy ClickGui module unbound so ONLY ClientThemeManager's bind opens ClickGUI
                    row.boundKey = -1;
                    setModuleBindKey(row.module, -1);
                    refreshModuleBindLabelIfNeeded(row, true);
                }
            }
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.options != null && mc.options.keyMappings != null) {
                boolean changed = false;
                for (KeyMapping km : mc.options.keyMappings) {
                    if (km == null) continue;
                    String kmName = km.getName();
                    if (kmName == null) continue;
                    String low = kmName.toLowerCase(Locale.ROOT);
                    if (low.contains("clickgui") || (low.contains("attrium") && low.contains("gui"))) {
                        // Unbind legacy Fabric/vanilla KeyMapping so ONLY ClientThemeManager's unified bind opens ClickGUI
                        km.setKey(InputConstants.UNKNOWN);
                        changed = true;
                    }
                }
                if (changed) {
                    KeyMapping.resetMapping();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public boolean isSearchBarFocused() {
        return searchFocused || configInputFocused || friendInputFocused || activeStringSettingEntry != null || bindingRow != null || listeningForFriendBind || listeningForGuiKeybind || listeningForPanicKeybind;
    }

    public static Style getNunitoBoldStyle() {
        initIsolatedNunitoStylesOnce();
        return nunitoBoldStyle != null ? nunitoBoldStyle : nunitoRegularStyle;
    }

    public boolean isHudTabActive() {
        return activeTopTabIndex == 2;
    }

    public List<Module> getDiscoveredModulesSnapshot() {
        ensureModuleCacheReady();
        refreshBindConflictScan();
        List<Module> list = new ArrayList<>(allModuleRows.length);
        for (CachedModuleRow row : allModuleRows) {
            if (row == null || HudManager.isLegacyHudModuleName(row.name)) continue;
            if (row != null && row.module != null) {
                list.add(row.module);
            }
        }
        return list;
    }

    private void refreshBindConflictScan() {
        BindModeManager.beginConflictScan();
        if (allModuleRows == null) {
            return;
        }
        for (int i = 0; i < allModuleRows.length; i++) {
            CachedModuleRow rScan = allModuleRows[i];
            if (rScan == null || HudManager.isLegacyHudModuleName(rScan.name)) {
                continue;
            }
            if ("ClickGUI".equalsIgnoreCase(rScan.name) || "ClickGui".equalsIgnoreCase(rScan.name)) {
                continue;
            }
            int k = resolveEffectiveBindKey(rScan);
            if (k != -1 && k != 0 && k != GLFW.GLFW_KEY_UNKNOWN) {
                BindModeManager.recordBoundKey(k);
            }
        }
    }

    public int getBoundKeyForModule(Module mod) {
        if (mod == null) return -1;
        ensureModuleCacheReady();
        for (CachedModuleRow row : allModuleRows) {
            if (row != null && row.module == mod) {
                return resolveEffectiveBindKey(row);
            }
        }
        return getModuleBindKey(mod);
    }


    public static Style getNunitoRegularStyle() {
        initIsolatedNunitoStylesOnce();
        return nunitoRegularStyle;
    }

    private static void initIsolatedNunitoStylesOnce() {
        if (nunitoStylesInitialized) {
            return;
        }
        nunitoStylesInitialized = true;
        boolean hasInterMedium = GlassClickGuiScreen.class.getResource("/assets/attrium/font/inter_medium.json") != null
                && GlassClickGuiScreen.class.getResource("/assets/attrium/font/inter_medium.otf") != null;
        boolean hasInterSemiBold = GlassClickGuiScreen.class.getResource("/assets/attrium/font/inter_semibold.json") != null
                && GlassClickGuiScreen.class.getResource("/assets/attrium/font/inter_semibold.otf") != null;
        if (hasInterMedium) {
            Style resolvedMed = loadIsolatedFontStyle("attrium", "inter_medium");
            nunitoRegularStyle = resolvedMed != null ? resolvedMed.withBold(false) : Style.EMPTY.withBold(false);
            if (hasInterSemiBold) {
                Style resolvedSemi = loadIsolatedFontStyle("attrium", "inter_semibold");
                nunitoBoldStyle = resolvedSemi != null ? resolvedSemi.withBold(false) : nunitoRegularStyle;
            } else {
                nunitoBoldStyle = nunitoRegularStyle;
            }
            return;
        }
        boolean hasNunitoAssets = GlassClickGuiScreen.class.getResource("/assets/attrium/font/nunito_regular.json") != null
                && GlassClickGuiScreen.class.getResource("/assets/attrium/font/nunito_regular.ttf") != null;
        if (hasNunitoAssets) {
            Style resolvedRegular = loadIsolatedFontStyle("attrium", "nunito_regular");
            nunitoRegularStyle = resolvedRegular != null ? resolvedRegular.withBold(false) : Style.EMPTY.withBold(false);
        } else {
            nunitoRegularStyle = Style.EMPTY.withBold(false);
        }
        nunitoBoldStyle = nunitoRegularStyle;
    }

    private static Style loadIsolatedFontStyle(String namespace, String path) {
        try {
            Object sampleRl = BuiltInRegistries.ITEM.getKey(Items.APPLE);
            if (sampleRl == null) {
                return null;
            }
            Class<?> rlClass = sampleRl.getClass();
            String safeNamespace = namespace.toLowerCase(Locale.ROOT);
            String safePath = path.toLowerCase(Locale.ROOT);
            String expectedString = safeNamespace + ":" + safePath;
            Object fontId = null;

            for (Method m : rlClass.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers())
                        && m.getParameterCount() == 2
                        && m.getParameterTypes()[0] == String.class
                        && m.getParameterTypes()[1] == String.class
                        && rlClass.isAssignableFrom(m.getReturnType())) {
                    try {
                        m.setAccessible(true);
                        Object candidate = m.invoke(null, safeNamespace, safePath);
                        if (candidate != null && expectedString.equals(candidate.toString())) {
                            fontId = candidate;
                            break;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }

            if (fontId == null) {
                for (Method m : rlClass.getDeclaredMethods()) {
                    if (Modifier.isStatic(m.getModifiers())
                            && m.getParameterCount() == 1
                            && m.getParameterTypes()[0] == String.class
                            && rlClass.isAssignableFrom(m.getReturnType())) {
                        try {
                            m.setAccessible(true);
                            Object candidate = m.invoke(null, expectedString);
                            if (candidate != null && expectedString.equals(candidate.toString())) {
                                fontId = candidate;
                                break;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }

            if (fontId != null) {
                for (Method wm : Style.class.getDeclaredMethods()) {
                    if (!Modifier.isStatic(wm.getModifiers())
                            && wm.getParameterCount() == 1
                            && wm.getReturnType() == Style.class) {
                        Class<?> paramType = wm.getParameterTypes()[0];
                        if (paramType.isAssignableFrom(rlClass)) {
                            wm.setAccessible(true);
                            Style result = (Style) wm.invoke(Style.EMPTY, fontId);
                            if (result != null) {
                                return result.withBold(false);
                            }
                        } else if (!paramType.isPrimitive()
                                && paramType != String.class
                                && paramType != Boolean.class
                                && paramType != Integer.class) {
                            for (Constructor<?> ctor : paramType.getDeclaredConstructors()) {
                                if (ctor.getParameterCount() == 1
                                        && ctor.getParameterTypes()[0].isAssignableFrom(rlClass)) {
                                    ctor.setAccessible(true);
                                    Object fontDesc = ctor.newInstance(fontId);
                                    wm.setAccessible(true);
                                    Style result = (Style) wm.invoke(Style.EMPTY, fontDesc);
                                    if (result != null) {
                                        return result.withBold(false);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * Identifies whether a module row is a pure keybind-driven Action Macro (AutoLunge)
     * rather than an ON/OFF toggleable module.
     */
    private static boolean isElytraHelperRow(CachedModuleRow row) {
        if (row == null) return false;
        if ("ElytraHelper".equalsIgnoreCase(row.name)) return true;
        return row.module != null && "ElytraHelper".equalsIgnoreCase(row.module.getClass().getSimpleName());
    }

    private static void invokeStaticMacroTick(Module mod, Minecraft mc, int key) {
        if (mod == null) return;
        try {
            Method m = mod.getClass().getMethod("tickMacroGlobal", Minecraft.class, int.class);
            m.invoke(null, mc, key);
        } catch (Throwable ignored) {
        }
    }

    private static void invokeStaticMacroSetKey(Module mod, int key) {
        if (mod == null) return;
        try {
            Method m = mod.getClass().getMethod("setMacroBoundKey", int.class);
            m.invoke(null, key);
        } catch (Throwable ignored) {
        }
    }

    private static int invokeStaticMacroGetKey(Module mod) {
        if (mod == null) return -1;
        try {
            Method m = mod.getClass().getMethod("getMacroBoundKey");
            Object v = m.invoke(null);
            if (v instanceof Number n) return n.intValue();
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static void invokeStaticMacroCallback(Module mod, int key) {
        if (mod == null) return;
        try {
            Method m = mod.getClass().getMethod("onMacroKeyPressedFromCallback", int.class);
            m.invoke(null, key);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isActionMacroRow(CachedModuleRow row) {
        if (row == null) {
            return false;
        }
        return (row.module instanceof LungeHelper)
                || (row.module instanceof AutoPearlCatch)
                || "LungeHelper".equalsIgnoreCase(row.name)
                || "AutoLunge".equalsIgnoreCase(row.name)
                || "Lunge".equalsIgnoreCase(row.name)
                || "ElytraHelper".equalsIgnoreCase(row.name)
                || "AutoPearlCatch".equalsIgnoreCase(row.name);
    }

    @Override
    protected void init() {
        super.init();
        initIsolatedNunitoStylesOnce();
        ensureGlfwCallbacksHooked();
        ensureModuleCacheReady();
        windowGeometryDirty = true;
        layoutDirty = true;
        processDirtyCachesIfNeeded();
        lastFrameTimeNs = System.nanoTime();
    }

    private void ensureModuleCacheReady() {
        if (!moduleRegistryInitialized || allModuleRows.length == 0) {
            rebuildModuleCacheFromRegistry();
            moduleRegistryInitialized = true;
            stringWidthsDirty = true;
            filterDirty = true;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // Zero background blur shader overhead
    }

    public void onMouseScroll(double verticalDelta) {
        if (verticalDelta == 0.0D) {
            return;
        }
        float step = (float) (-verticalDelta * 36.0D);
        if (activeTopTabIndex == 4) {
            ClientTabRenderer.onScroll(verticalDelta);
        } else if (activeTopTabIndex == 1) {
            configTargetScrollOffset = Mth.clamp(configTargetScrollOffset + step, 0.0F, configMaxScrollOffset);
        } else if (activeTopTabIndex == 2) {
            hudTargetScrollOffset = Mth.clamp(hudTargetScrollOffset + step, 0.0F, hudMaxScrollOffset);
        } else if (activeTopTabIndex == 3) {
            friendTargetScrollOffset = Mth.clamp(friendTargetScrollOffset + step, 0.0F, friendMaxScrollOffset);
        } else if (activeTopTabIndex == 5) {
            updaterTargetScrollOffset = Mth.clamp(updaterTargetScrollOffset + step, 0.0F, updaterMaxScrollOffset);
        } else {
            targetScrollOffset = Mth.clamp(targetScrollOffset + step, 0.0F, maxScrollOffset);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (HudManager.isLayoutEditorActive() && HudManager.handleLayoutEditorScroll(mouseX, mouseY, scrollY)) {
            saveConfigNow();
            return true;
        }
        lastScrollActivityMs = System.currentTimeMillis();
        onMouseScroll(scrollY);
        return true;
    }

    // =========================================================================
    // Global In-Game Keybind & AutoLunge Action Macro Listener
    // =========================================================================
    public static void pollGlobalKeybinds() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.getWindow() == null) {
            return;
        }
        GlassClickGuiScreen gui = getInstance();
        gui.ensureGlfwCallbacksHooked();
        gui.ensureModuleCacheReady();

        if (mc.screen != null) {
            for (int i = 0; i < gui.allModuleRows.length; i++) {
                gui.allModuleRows[i].wasKeyDownInGame = false;
            }
            // Allow AutoLunge to restore previousSlot if a GUI screen was opened while holding the bind
            wasClickGuiKeyDownInGame = true;
            if (FreelookManager.isFreelooking() && FreelookManager.isHoldMode()) {
                FreelookManager.deactivate(mc);
                attrium.ru.api.module.impl.player.FreeLook fl = attrium.ru.api.module.impl.player.FreeLook.getInstance();
                if (fl != null && fl.isEnabled()) {
                    fl.setEnabled(false);
                }
            }
            // Never tick LungeHelper from pollGlobalKeybinds() (causes GrimAC Post flags)
            return;
        }

        long windowHandle = mc.getWindow().handle();
        if (windowHandle == 0L) {
            return;
        }

        long nowMs = System.currentTimeMillis();

        // Poll ClickGUI keybind (supports keyboard keys & mouse buttons)
        int clickGuiKey = ClientThemeManager.getClickGuiKey();
        boolean guiKeyDown;
        if (clickGuiKey <= -102) {
            int btn = -100 - clickGuiKey;
            guiKeyDown = btn >= GLFW.GLFW_MOUSE_BUTTON_MIDDLE && btn <= GLFW.GLFW_MOUSE_BUTTON_LAST
                    && GLFW.glfwGetMouseButton(windowHandle, btn) == GLFW.GLFW_PRESS;
        } else {
            guiKeyDown = clickGuiKey >= GLFW.GLFW_KEY_SPACE && clickGuiKey <= GLFW.GLFW_KEY_LAST
                    && (InputConstants.isKeyDown(mc.getWindow(), clickGuiKey)
                    || GLFW.glfwGetKey(windowHandle, clickGuiKey) == GLFW.GLFW_PRESS);
        }
        if (guiKeyDown && !wasClickGuiKeyDownInGame) {
            wasClickGuiKeyDownInGame = true;
            openClickGuiFromBind(mc);
            return;
        }
        wasClickGuiKeyDownInGame = guiKeyDown;

        boolean lungeRowHandled = false;

        for (int i = 0; i < gui.allModuleRows.length; i++) {
            CachedModuleRow row = gui.allModuleRows[i];
            int key = gui.resolveEffectiveBindKey(row);

            // Action Macros (LungeHelper & ElytraHelper): sync bound key ONLY; ticking runs strictly in Manager START_CLIENT_TICK
            if (isActionMacroRow(row)) {
                if (key != -1 && key != 0 && key != GLFW.GLFW_KEY_UNKNOWN) {
                    invokeStaticMacroSetKey(row.module, key);
                }
                if (row.module instanceof LungeHelper) {
                    lungeRowHandled = true;
                }
                continue;
            }

            if (key == -1 || key == 0 || key == GLFW.GLFW_KEY_UNKNOWN) {
                row.wasKeyDownInGame = false;
                continue;
            }

            if ("ClickGUI".equalsIgnoreCase(row.name) || "ClickGui".equalsIgnoreCase(row.name)) {
                continue;
            }

            boolean isDown;
            if (key < -1) {
                int btn = -100 - key;
                isDown = btn >= 0 && btn <= GLFW.GLFW_MOUSE_BUTTON_LAST
                        && GLFW.glfwGetMouseButton(windowHandle, btn) == GLFW.GLFW_PRESS;
            } else {
                isDown = key >= GLFW.GLFW_KEY_SPACE && key <= GLFW.GLFW_KEY_LAST
                        && (InputConstants.isKeyDown(mc.getWindow(), key)
                        || GLFW.glfwGetKey(windowHandle, key) == GLFW.GLFW_PRESS);
            }

            if (row.name != null && row.name.equalsIgnoreCase("Freelook") && FreelookManager.isHoldMode()) {
                if (isDown && !row.module.isEnabled()) {
                    row.module.setEnabled(true);
                } else if (!isDown && row.module.isEnabled()) {
                    row.module.setEnabled(false);
                }
                row.wasKeyDownInGame = isDown;
                continue;
            }
            if (BindModeManager.isHoldMode(row.name)) {
                if (isDown && !row.module.isEnabled()) {
                    row.module.setEnabled(true);
                } else if (!isDown && row.module.isEnabled()) {
                    row.module.setEnabled(false);
                }
                row.wasKeyDownInGame = isDown;
                continue;
            }
            if (isDown && !row.wasKeyDownInGame) {
                if (nowMs - row.lastBindTriggerMs > 60L) {
                    row.lastBindTriggerMs = nowMs;
                    row.module.toggle();
                    gui.saveConfigNow();
                }
            }
            row.wasKeyDownInGame = isDown;
        }

        // LungeHelper ticks strictly inside Manager.java START_CLIENT_TICK (never from pollGlobalKeybinds)

        int fKey = FriendManager.getFriendBindKey();
        if (fKey != -1 && fKey != 0 && fKey != GLFW.GLFW_KEY_UNKNOWN) {
            boolean fDown;
            if (fKey < -1) {
                int btn = -100 - fKey;
                fDown = btn >= 0 && btn <= GLFW.GLFW_MOUSE_BUTTON_LAST
                        && GLFW.glfwGetMouseButton(windowHandle, btn) == GLFW.GLFW_PRESS;
            } else {
                fDown = fKey >= GLFW.GLFW_KEY_SPACE && fKey <= GLFW.GLFW_KEY_LAST
                        && (InputConstants.isKeyDown(mc.getWindow(), fKey)
                        || GLFW.glfwGetKey(windowHandle, fKey) == GLFW.GLFW_PRESS);
            }
            FriendManager.pollFriendKeybindInGame(mc, fDown);
        } else {
            FriendManager.pollFriendKeybindInGame(mc, false);
        }
    }

    private boolean onGlobalKeyPressFromCallback(int key) {
        if (key <= 0 || key == GLFW.GLFW_KEY_UNKNOWN) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null || mc.screen != null) {
            return false;
        }
        ensureModuleCacheReady();
        int clickGuiKey = ClientThemeManager.getClickGuiKey();
        if (clickGuiKey > 0 && clickGuiKey != GLFW.GLFW_KEY_UNKNOWN && key == clickGuiKey) {
            if (mc.isSameThread()) {
                openClickGuiFromBind(mc);
            } else {
                mc.execute(() -> openClickGuiFromBind(mc));
            }
            return true;
        }
        long nowMs = System.currentTimeMillis();
        for (int i = 0; i < allModuleRows.length; i++) {
            CachedModuleRow row = allModuleRows[i];
            if ("ClickGUI".equalsIgnoreCase(row.name) || "ClickGui".equalsIgnoreCase(row.name)) {
                continue;
            }
            // Forward GLFW key press directly to Action Macros (LungeHelper & ElytraHelper)
            if (isActionMacroRow(row)) {
                int boundMacro = resolveEffectiveBindKey(row);
                if (boundMacro == key) {
                    invokeStaticMacroCallback(row.module, key);
                }
                continue;
            }
            int bound = resolveEffectiveBindKey(row);
            if (bound == key) {
                if (row.name != null && row.name.equalsIgnoreCase("Freelook") && FreelookManager.isHoldMode()) {
                    if (!row.module.isEnabled()) {
                        row.module.setEnabled(true);
                    }
                    row.wasKeyDownInGame = true;
                    continue;
                }
                row.wasKeyDownInGame = true;
                if (nowMs - row.lastBindTriggerMs > 60L) {
                    row.lastBindTriggerMs = nowMs;
                    row.module.toggle();
                    saveConfigNow();
                }
            }
        }
        return false;
    }

    private static int lerpColor(int c1, int c2, float t) {
        float clamped = Mth.clamp(t, 0.0F, 1.0F);
        if (clamped <= 0.001F) return c1;
        if (clamped >= 0.999F) return c2;

        int a1 = (c1 >>> 24) & 0xFF;
        int r1 = (c1 >>> 16) & 0xFF;
        int g1 = (c1 >>> 8) & 0xFF;
        int b1 = c1 & 0xFF;

        int a2 = (c2 >>> 24) & 0xFF;
        int r2 = (c2 >>> 16) & 0xFF;
        int g2 = (c2 >>> 8) & 0xFF;
        int b2 = c2 & 0xFF;

        int a = Math.round(a1 + (a2 - a1) * clamped);
        int r = Math.round(r1 + (r2 - r1) * clamped);
        int g = Math.round(g1 + (g2 - g1) * clamped);
        int b = Math.round(b1 + (b2 - b1) * clamped);

        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int multiplyAlpha(int color, float factor) {
        int baseAlpha = (color >>> 24) & 0xFF;
        int scaledAlpha = Mth.clamp(Math.round(baseAlpha * factor), 0, 255);
        return (scaledAlpha << 24) | (color & 0x00FFFFFF);
    }

    private void resetBatchQueues() {
        bgQuadCount = 0;
        textQueueCount = 0;
    }

    private void enqueueBgQuad(int x1, int y1, int x2, int y2, int color) {
        if (x2 <= x1 || y2 <= y1 || (color >>> 24) == 0 || bgQuadCount >= MAX_BATCHED_QUADS) {
            return;
        }
        int idx = bgQuadCount * 5;
        bgQuadQueue[idx] = x1;
        bgQuadQueue[idx + 1] = y1;
        bgQuadQueue[idx + 2] = x2;
        bgQuadQueue[idx + 3] = y2;
        bgQuadQueue[idx + 4] = color;
        bgQuadCount++;
    }

    // [ATTRIUM-6X-FAST-NO-BOUNCE]
    private void drawRoundedRect(int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) {
            return;
        }
        int r = Mth.clamp(Math.min(radius, Math.min(w / 2, h / 2)), 0, MAX_PRECOMPUTED_RADIUS);
        if (r <= 1) {
            enqueueBgQuad(x, y, x + w, y + h, color);
            return;
        }

        int[] insets = AA_SOLID_INSET[r];
        // Find first row with inset == 0 so all full-width rows merge into the single center body fill!
        int cornerRows = r;
        while (cornerRows > 0 && insets[cornerRows - 1] == 0) {
            cornerRows--;
        }

        int centerTop = y + cornerRows;
        int centerBot = y + h - cornerRows;
        if (centerBot > centerTop) {
            enqueueBgQuad(x, centerTop, x + w, centerBot, color);
        }

        // Merge consecutive corner rows that share the same inset into a single taller band (~82% fewer fills!)
        int dy = 0;
        while (dy < cornerRows) {
            int inset = insets[dy];
            int runEnd = dy + 1;
            while (runEnd < cornerRows && insets[runEnd] == inset) {
                runEnd++;
            }
            int bandH = runEnd - dy;
            int lx = x + inset;
            int rx = x + w - inset;
            if (rx > lx) {
                int topY = y + dy;
                enqueueBgQuad(lx, topY, rx, topY + bandH, color);
                int botY = y + h - runEnd;
                if (botY >= topY + bandH) {
                    enqueueBgQuad(lx, botY, rx, botY + bandH, color);
                }
            }
            dy = runEnd;
        }
    }

    private void enqueueComponentText(Component comp, int x, int y, int color) {
        if (comp == null || textQueueCount >= MAX_BATCHED_TEXTS) {
            return;
        }
        textComponentQueue[textQueueCount] = comp;
        int idx = textQueueCount * 3;
        textCoordsAndColorQueue[idx] = x;
        textCoordsAndColorQueue[idx + 1] = y;
        textCoordsAndColorQueue[idx + 2] = color;
        textQueueCount++;
    }

    private void flushBatchedRenderPasses(GuiGraphics guiGraphics) {
        for (int i = 0; i < bgQuadCount; i++) {
            int idx = i * 5;
            guiGraphics.fill(
                    bgQuadQueue[idx],
                    bgQuadQueue[idx + 1],
                    bgQuadQueue[idx + 2],
                    bgQuadQueue[idx + 3],
                    bgQuadQueue[idx + 4]
            );
        }

        for (int i = 0; i < textQueueCount; i++) {
            int idx = i * 3;
            guiGraphics.drawString(
                    this.font,
                    textComponentQueue[i],
                    textCoordsAndColorQueue[idx],
                    textCoordsAndColorQueue[idx + 1],
                    textCoordsAndColorQueue[idx + 2],
                    false
            );
            textComponentQueue[i] = null;
        }

        resetBatchQueues();
    }

    private void processDirtyCachesIfNeeded() {
        float curGuiScale = Math.max(0.75F, ClientThemeManager.getAnimatedGuiScale());
        if (this.width != lastScreenWidth
                || this.height != lastScreenHeight
                || Math.abs(curGuiScale - lastAppliedGuiScale) > 0.004F) {
            lastScreenWidth = this.width;
            lastScreenHeight = this.height;
            lastAppliedGuiScale = curGuiScale;
            windowGeometryDirty = true;
            layoutDirty = true;
        }

        if (stringWidthsDirty && this.font != null) {
            cacheAllStaticStringWidths();
            stringWidthsDirty = false;
            windowGeometryDirty = true;
        }

        if (windowGeometryDirty && this.font != null) {
            recomputeWindowGeometry();
            windowGeometryDirty = false;
            layoutDirty = true;
        }

        if (filterDirty) {
            rebuildFilteredModuleList();
            filterDirty = false;
            layoutDirty = true;
        }

        if (layoutDirty) {
            recalculateRowYOffsets();
            layoutDirty = false;
        }
    }

    private void cacheAllStaticStringWidths() {
        chevronCollapsedComponent = Component.literal(">").withStyle(nunitoRegularStyle);
        chevronExpandedComponent = Component.literal("v").withStyle(nunitoRegularStyle);
        bindDotsComponent = Component.literal("...").withStyle(nunitoRegularStyle);
        clearXComponent = Component.literal("x").withStyle(nunitoRegularStyle);
        backspaceLtComponent = Component.literal("<").withStyle(nunitoRegularStyle);
        slashComponent = Component.literal("/").withStyle(nunitoRegularStyle);
        clientAudioHeaderComponent = Component.literal("Client Audio & Tactile Mixer").withStyle(nunitoRegularStyle);

        for (int i = 0; i < TOP_TABS.length; i++) {
            topTabComponents[i] = Component.literal(TOP_TABS[i]).withStyle(nunitoRegularStyle);
            String msg = TOP_TABS[i] + " panel is synchronized with your active client profile.";
            cachedSecondaryTabComponents[i] = Component.literal(msg).withStyle(nunitoRegularStyle);
            cachedSecondaryTabMessageWidths[i] = this.font.width(cachedSecondaryTabComponents[i]);
        }

        for (int i = 0; i < CATEGORY_PILLS.length; i++) {
            categoryPillComponents[i] = Component.literal(CATEGORY_PILLS[i]).withStyle(nunitoRegularStyle);
        }

        if (clientTabUiVolumeEntry != null) {
            clientTabUiVolumeEntry.cachedNameWidth = this.font.width(clientTabUiVolumeEntry.nameComponent);
            updateCachedSliderStringIfNeeded(clientTabUiVolumeEntry);
        }

        for (int i = 0; i < allModuleRows.length; i++) {
            CachedModuleRow row = allModuleRows[i];
            refreshModuleBindLabelIfNeeded(row, true);
            for (int s = 0; s < row.settings.length; s++) {
                CachedSettingEntry se = row.settings[s];
                se.cachedNameWidth = this.font.width(se.nameComponent);
                for (int m = 0; m < se.modeOptions.length; m++) {
                    int pad = (se.type == 2) ? 12 : 10;
                    se.modePillWidths[m] = this.font.width(se.modeOptionComponents[m]) + pad;
                }
                if (se.type == 1) {
                    updateCachedSliderStringIfNeeded(se);
                } else if (se.type == 5) {
                    updateCachedRangeStringIfNeeded(se);
                }
            }
        }
    }

    private void updateCachedSliderStringIfNeeded(CachedSettingEntry se) {
        NumberSetting ns = (NumberSetting) se.setting;
        double val = ns.getValue();
        if (Double.compare(val, se.lastCachedNumberValue) != 0 || se.cachedFormattedValue.isEmpty()) {
            se.lastCachedNumberValue = val;
            se.cachedFormattedValue = formatSliderValue(val, se.step);
            se.cachedValueComponent = Component.literal(se.cachedFormattedValue).withStyle(nunitoRegularStyle);
            if (this.font != null) {
                se.cachedValueTextWidth = this.font.width(se.cachedValueComponent);
            }
        }
    }

    private void updateCachedRangeStringIfNeeded(CachedSettingEntry se) {
        RangeSetting rs = (RangeSetting) se.setting;
        double lo = rs.getLowValue();
        double hi = rs.getHighValue();
        if (Double.compare(lo, se.lastCachedRangeLow) != 0
                || Double.compare(hi, se.lastCachedRangeHigh) != 0
                || se.cachedFormattedValue.isEmpty()) {
            se.lastCachedRangeLow = lo;
            se.lastCachedRangeHigh = hi;
            String sfx = rs.getSuffix();
            se.cachedFormattedValue = formatSliderValue(lo, se.step) + " - " + formatSliderValue(hi, se.step) + sfx;
            se.cachedValueComponent = Component.literal(se.cachedFormattedValue).withStyle(nunitoRegularStyle);
            if (this.font != null) {
                se.cachedValueTextWidth = this.font.width(se.cachedValueComponent);
            }
        }
    }

    private void recomputeWindowGeometry() {
        float activeScale = Math.max(0.75F, ClientThemeManager.getAnimatedGuiScale());
        int availW = Math.max(300, (int) Math.floor((this.width - 16) / activeScale));
        int availH = Math.max(200, (int) Math.floor((this.height - 16) / activeScale));

        winW = Math.min(BASE_WINDOW_WIDTH, availW);
        winH = Math.min(BASE_WINDOW_HEIGHT, availH);
        winX = (this.width - winW) / 2;
        winY = (this.height - winH) / 2;

        int totalTopNavW = 0;
        for (int i = 0; i < TOP_TABS.length; i++) {
            int labelW = this.font.width(topTabComponents[i] != null ? topTabComponents[i] : Component.literal(TOP_TABS[i]));
            int w = labelW + 18;
            topTabW[i] = w;
            totalTopNavW += w + (i > 0 ? 4 : 0);
        }
        int curTopX = winX + (winW - totalTopNavW) / 2;
        for (int i = 0; i < TOP_TABS.length; i++) {
            int labelW = topTabW[i] - 18;
            topTabX[i] = curTopX;
            topTabTextX[i] = curTopX + (topTabW[i] - labelW) / 2;
            curTopX += topTabW[i] + 4;
        }
        navContainerX = topTabX[0] - 6;
        navContainerW = (topTabX[TOP_TABS.length - 1] + topTabW[TOP_TABS.length - 1]) - navContainerX + 6;
        navContainerY = winY + 11;
        navContainerH = 22;

        listLeft = winX + LIST_SIDE_PADDING;
        listTop = winY + HEADER_HEIGHT;
        listRight = winX + winW - LIST_SIDE_PADDING;
        listBottom = winY + winH - 12;
        listHeight = Math.max(48, listBottom - listTop);
        rowWidth = Math.max(200, (listRight - listLeft) - 8);

        // Compute category pill widths first, then fit Search bar cleanly so ALL pills stay visible
        int innerBarW = listRight - listLeft;
        int pillPad = innerBarW < 420 ? 10 : 14;
        int pillGap = innerBarW < 420 ? 3 : 5;
        int totalPillsW = 0;
        for (int i = 0; i < CATEGORY_PILLS.length; i++) {
            int labelW = this.font.width(categoryPillComponents[i] != null ? categoryPillComponents[i] : Component.literal(CATEGORY_PILLS[i]));
            int pw = labelW + pillPad;
            categoryPillW[i] = pw;
            totalPillsW += pw + (i > 0 ? pillGap : 0);
        }

        searchBoxX = listLeft;
        searchBoxY = winY + 42;
        int preferredSearchW = Math.min(182, (int) (winW * 0.31F));
        int maxSearchFit = innerBarW - totalPillsW - 10;
        searchBoxW = Mth.clamp(Math.min(preferredSearchW, maxSearchFit), 76, 182);
        searchBoxH = 22;
        searchBtnY = searchBoxY + 4;
        searchClearBtnX = searchBoxX + searchBoxW - 18;
        searchBackspaceBtnX = searchClearBtnX - 19;
        searchSlashBadgeX = searchBoxX + searchBoxW - 19;

        int curPillX = searchBoxX + searchBoxW + 8;
        for (int i = 0; i < CATEGORY_PILLS.length; i++) {
            int pw = categoryPillW[i];
            int labelW = this.font.width(categoryPillComponents[i] != null ? categoryPillComponents[i] : Component.literal(CATEGORY_PILLS[i]));
            categoryPillX[i] = curPillX;
            categoryPillTextX[i] = curPillX + (pw - labelW) / 2;
            curPillX += pw + pillGap;
        }
    }

    // [ATTRIUM-GLOBAL-SEARCH-FAV-V2]
    private static boolean matchesGlobalSearchV2(CachedModuleRow row, String q) {
        if (row.nameLower.contains(q) || row.descriptionLower.contains(q)) {
            return true;
        }
        if (row.settings != null) {
            for (int s = 0; s < row.settings.length; s++) {
                CachedSettingEntry se = row.settings[s];
                if (se != null && se.name != null && se.name.toLowerCase(Locale.ROOT).contains(q)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void enqueueVectorStarIcon(int x, int y, int col) {
        // Crisp 7x7 vector star (zero Unicode font glyph dependency)
        drawRoundedRect(x + 3, y, 1, 7, 0, col);
        drawRoundedRect(x, y + 3, 7, 1, 0, col);
        drawRoundedRect(x + 2, y + 2, 3, 3, 0, col);
        drawRoundedRect(x + 1, y + 1, 1, 1, 0, col);
        drawRoundedRect(x + 5, y + 1, 1, 1, 0, col);
        drawRoundedRect(x + 1, y + 5, 1, 1, 0, col);
        drawRoundedRect(x + 5, y + 5, 1, 1, 0, col);
    }

    private void rebuildFilteredModuleList() {
        int count = 0;
        boolean filterBySearch = !searchQueryLower.isEmpty();
        // Global search ignores active category pill so searching finds ANY module across ALL categories
        boolean filterByCategory = activeCategoryIndex > 0 && !filterBySearch;

        // Pass 1: Pinned Favorite modules first
        for (int i = 0; i < allModuleRows.length; i++) {
            CachedModuleRow row = allModuleRows[i];
            if (!attrium.ru.manager.ModuleFavoritesManager.isFavorite(row.name)) continue;
            if (filterByCategory && row.categoryPillIndex != activeCategoryIndex) continue;
            if (filterBySearch && !matchesGlobalSearchV2(row, searchQueryLower)) continue;
            filteredRows[count++] = row;
        }
        // Pass 2: Non-favorite modules
        for (int i = 0; i < allModuleRows.length; i++) {
            CachedModuleRow row = allModuleRows[i];
            if (attrium.ru.manager.ModuleFavoritesManager.isFavorite(row.name)) continue;
            if (filterByCategory && row.categoryPillIndex != activeCategoryIndex) continue;
            if (filterBySearch && !matchesGlobalSearchV2(row, searchQueryLower)) continue;
            filteredRows[count++] = row;
        }
        filteredRowCount = count;
        layoutDirty = true;
    }

    // [ATTRIUM-2COL-BENTO-AND-PILLS]
    private int computeSettingRowHeight(CachedSettingEntry se, int drawerW) {
        if (se == null) {
            return SETTING_ROW_HEIGHT;
        }
        return switch (se.type) {
            case 0 -> SETTING_ROW_HEIGHT;
            case 1 -> (drawerW - se.cachedNameWidth - 68 >= 64) ? SETTING_ROW_HEIGHT : 38;
            case 4 -> (drawerW - se.cachedNameWidth - 34 >= 84) ? SETTING_ROW_HEIGHT : 42;
            case 5 -> 38;
            case 2, 3 -> {
                if (se.modeOptions == null || se.modeOptions.length == 0) {
                    yield SETTING_ROW_HEIGHT;
                }
                int gap = 3;
                int totalInlineW = 0;
                for (int m = 0; m < se.modeOptions.length; m++) {
                    totalInlineW += se.modePillWidths[m] + (m > 0 ? gap : 0);
                }
                int inlineAvail = drawerW - se.cachedNameWidth - 34;
                if (totalInlineW <= inlineAvail) {
                    yield SETTING_ROW_HEIGHT;
                }
                int wrapAvail = Math.max(64, drawerW - 28);
                int lines = 1;
                int curLineW = 0;
                for (int m = 0; m < se.modeOptions.length; m++) {
                    int pw = Math.min(wrapAvail, Math.max(24, se.modePillWidths[m]));
                    if (curLineW > 0 && curLineW + gap + pw > wrapAvail) {
                        lines++;
                        curLineW = pw;
                    } else {
                        curLineW = (curLineW == 0) ? pw : (curLineW + gap + pw);
                    }
                }
                yield 19 + lines * 20 + 4;
            }
            default -> SETTING_ROW_HEIGHT;
        };
    }

    private int computeFullDrawerHeightForRow(CachedModuleRow row, int drawerW) {
        if (row == null || row.settings == null) {
            return 0;
        }
        int sum = 0;
        for (int s = 0; s < row.settings.length; s++) {
            CachedSettingEntry se = row.settings[s];
            if (se != null && se.visible) {
                sum += computeSettingRowHeight(se, drawerW);
            }
        }
        return sum > 0 ? (sum + 12) : 0;
    }

    private void recalculateRowYOffsets() {
        boolean twoCol = rowWidth >= 500;
        int colGap = 8;
        int colW = twoCol ? (rowWidth - colGap) / 2 : rowWidth;
        int col0X = listLeft;
        int col1X = listLeft + colW + colGap;
        int col0Y = 0;
        int col1Y = 0;

        for (int i = 0; i < filteredRowCount; i++) {
            CachedModuleRow row = filteredRows[i];

            int visSettings = 0;
            if (row.expanded || row.expandAnim > 0.01F || row.animatedDrawerHeight > 0.5F) {
                for (int s = 0; s < row.settings.length; s++) {
                    CachedSettingEntry se = row.settings[s];
                    se.visible = se.setting.isVisible();
                    if (se.visible) {
                        visSettings++;
                    }
                }
            }
            row.cachedVisibleSettingCount = visSettings;
            int animatedDrawerH = Math.max(0, Math.round(row.animatedDrawerHeight));
            row.cachedTotalHeight = ROW_HEIGHT + animatedDrawerH;

            if (!twoCol || (i & 1) == 0) {
                row.cachedColX = col0X;
                row.cachedColW = colW;
                row.cachedYOffset = col0Y;
                col0Y += row.cachedTotalHeight + ROW_GAP + 2;
            } else {
                row.cachedColX = col1X;
                row.cachedColW = colW;
                row.cachedYOffset = col1Y;
                col1Y += row.cachedTotalHeight + ROW_GAP + 2;
            }
        }

        int maxColY = twoCol ? Math.max(col0Y, col1Y) : col0Y;
        totalContentHeight = maxColY > 0 ? (maxColY + 12) : 0;
        maxScrollOffset = Math.max(0.0F, totalContentHeight - listHeight);
        targetScrollOffset = Mth.clamp(targetScrollOffset, 0.0F, maxScrollOffset);
        scrollOffset = Mth.clamp(scrollOffset, 0.0F, maxScrollOffset);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        if (!AuthService.isAuthorized()) { return; }
        long nowNs = System.nanoTime();
        float dtSeconds = lastFrameTimeNs == 0L
                ? 0.016F
                : Mth.clamp((nowNs - lastFrameTimeNs) / 1_000_000_000.0F, 0.001F, 0.05F);
        lastFrameTimeNs = nowNs;

        ClientThemeManager.tick(dtSeconds, true);

        if (activeTopTabIndex != lastObservedTopTab) {
            lastObservedTopTab = activeTopTabIndex;
            if (activeTopTabIndex == 4) {
                clientTabOpenTime = 0.0F;
                ClientTabRenderer.onTabOpened();
            } else if (activeTopTabIndex == 2) {
                hudTabOpenTime = 0.0F;
            } else if (activeTopTabIndex == 5) {
                updaterTabOpenTime = 0.0F;
                AutoUpdater.fetchRecentThreeReleasesAsync(false);
            }
        }
        if (activeTopTabIndex == 4) {
            clientTabOpenTime = Math.min(2.0F, clientTabOpenTime + dtSeconds);
        } else if (activeTopTabIndex == 2) {
            hudTabOpenTime = Math.min(2.0F, hudTabOpenTime + dtSeconds);
        } else if (activeTopTabIndex == 5) {
            updaterTabOpenTime = Math.min(2.0F, updaterTabOpenTime + dtSeconds);
        }

        processDirtyCachesIfNeeded();

        if (HudManager.isLayoutEditorActive()) {
            pollGlfwInputAndInteractions(mouseX, mouseY);
            stepAnimationsAndScroll(dtSeconds);
            HudManager.renderLayoutEditor(Minecraft.getInstance(), guiGraphics, this.font, mouseX, mouseY);
            return;
        }

        float guiScale = ClientThemeManager.getAnimatedGuiScale();
        float centerX = winX + winW * 0.5F;
        float centerY = winY + winH * 0.5F;
        int effMouseX = Math.round(centerX + (mouseX - centerX) / guiScale);
        int effMouseY = Math.round(centerY + (mouseY - centerY) / guiScale);

        pollGlfwInputAndInteractions(effMouseX, effMouseY);
        stepAnimationsAndScroll(dtSeconds);
        stepClientBentoAnimations(dtSeconds);
        processDirtyCachesIfNeeded();

        // Full-screen animated Background Dim vignette (0x00000000 -> 0x88000000)
        int dimCol = ClientThemeManager.getAnimatedBackdropDimColor();
        if ((dimCol >>> 24) > 1) {
            guiGraphics.fill(0, 0, this.width, this.height, dimCol);
        }

        boolean applyScale = Math.abs(guiScale - 1.0F) > 0.002F;
        if (applyScale) {
            guiGraphics.pose().pushMatrix();
            guiGraphics.pose().translate(centerX, centerY);
            guiGraphics.pose().scale(guiScale, guiScale);
            guiGraphics.pose().translate(-centerX, -centerY);
        }

        resetBatchQueues();
        // Frosted acrylic glass outer rim + translucent dark-slate core + soft top sheen (zero shader cost)
        drawRoundedRect(winX - 1, winY - 1, winW + 2, winH + 2, WINDOW_CORNER_RADIUS + 1, 0x38FFFFFF);
        drawRoundedRect(winX, winY, winW, winH, WINDOW_CORNER_RADIUS, ClientThemeManager.getWindowBgColor());
        drawRoundedRect(winX + 1, winY + 1, winW - 2, 44, WINDOW_CORNER_RADIUS - 1, 0x10FFFFFF);

        enqueueTopNavigationBar(dtSeconds, effMouseX, effMouseY);
        if (activeTopTabIndex == 0) {
            enqueueSubNavigationBar(dtSeconds, effMouseX, effMouseY);
        } else if (activeTopTabIndex == 1) {
            enqueueConfigsTopInputBar(effMouseX, effMouseY);
        } else if (activeTopTabIndex == 2) {
            enqueueHudTopBar(effMouseX, effMouseY);
        } else if (activeTopTabIndex == 3) {
            enqueueFriendsTopInputBar(effMouseX, effMouseY);
        } else if (activeTopTabIndex == 5) {
            enqueueUpdaterTopBar(effMouseX, effMouseY);
        }

        if (activeTopTabIndex == 0 && maxScrollOffset > 1.0F) {
            enqueueScrollbar();
        }
        flushBatchedRenderPasses(guiGraphics);

        int scX1 = applyScale ? Math.max(0, Math.round(centerX + (listLeft - centerX) * guiScale)) : listLeft;
        int scY1 = applyScale ? Math.max(0, Math.round(centerY + (listTop - centerY) * guiScale)) : listTop;
        int scX2 = applyScale ? Math.min(this.width, Math.round(centerX + (listRight - centerX) * guiScale)) : listRight;
        int scY2 = applyScale ? Math.min(this.height, Math.round(centerY + (listBottom - centerY) * guiScale)) : listBottom;

        if (activeTopTabIndex == 4) {
            // Bento dashboard renders across the full content area below the top navigation bar
            int bentoTop = navContainerY + navContainerH + 10;
            int scBentoY1 = applyScale ? Math.max(0, Math.round(centerY + (bentoTop - centerY) * guiScale)) : bentoTop;
            guiGraphics.enableScissor(scX1, scBentoY1, scX2, scY2);
            ClientTabRenderer.render(guiGraphics, this.font, listLeft, bentoTop, listRight - listLeft, Math.max(100, listBottom - bentoTop), dtSeconds, effMouseX, effMouseY, listeningForGuiKeybind, listeningForPanicKeybind, guiScale, centerX, centerY);
            guiGraphics.disableScissor();
        } else {
            guiGraphics.enableScissor(scX1, scY1, scX2, scY2);
            resetBatchQueues();
            if (activeTopTabIndex == 0) {
                enqueueScrollingModuleList(dtSeconds, effMouseX, effMouseY);
                flushBatchedRenderPasses(guiGraphics);
            } else if (activeTopTabIndex == 1) {
                renderConfigsListPanel(guiGraphics, dtSeconds, effMouseX, effMouseY);
            } else if (activeTopTabIndex == 2) {
                renderHudTabPanel(guiGraphics, dtSeconds, effMouseX, effMouseY);
            } else if (activeTopTabIndex == 3) {
                renderFriendsListPanel(guiGraphics, dtSeconds, effMouseX, effMouseY);
            } else if (activeTopTabIndex == 5) {
                renderUpdaterPanel(guiGraphics, dtSeconds, effMouseX, effMouseY);
            } else {
                enqueueSecondaryTabView();
                flushBatchedRenderPasses(guiGraphics);
            }
            guiGraphics.disableScissor();
        }

        if (applyScale) {
            guiGraphics.pose().popMatrix();
        }
    }

    private int guardRetryBtnX = 0, guardRetryBtnY = 0, guardRetryBtnW = 0, guardRetryBtnH = 0;
    private String guardRetryTabKey = null;

    private String getActiveTabGuardKey() {
        return switch (activeTopTabIndex) {
            case 0 -> "Modules";
            case 1 -> "Configs";
            case 2 -> "HUD";
            case 3 -> "Friends";
            case 4 -> "Client";
            default -> "Tab";
        };
    }

    private void renderSafeGuardFallbackCard(GuiGraphics guiGraphics, String tabKey, int x, int y, int w, int h, int mouseX, int mouseY) {
        int cardW = Math.min(260, Math.max(170, w - 24));
        int cardH = 74;
        int cx = x + (w - cardW) / 2;
        int cy = y + Math.max(12, (h - cardH) / 3);
        drawRoundedRect(cx - 1, cy - 1, cardW + 2, cardH + 2, 10, 0x88F87171);
        drawRoundedRect(cx, cy, cardW, cardH, 9, 0xE612151E);

        Component title = Component.literal(tabKey + " Tab Paused").withStyle(HudManager.getBoldStyle());
        guiGraphics.drawString(this.font, title, cx + (cardW - this.font.width(title)) / 2, cy + 12, 0xFFFCA5A5, false);

        String err = "Isolated by RenderSafeGuard (" + RenderSafeGuard.getPanelErrorSummary(tabKey) + ")";
        Component sub = Component.literal(err).withStyle(nunitoRegularStyle);
        guiGraphics.drawString(this.font, sub, cx + (cardW - this.font.width(sub)) / 2, cy + 27, 0xFFCBD5E1, false);

        guardRetryBtnW = 84;
        guardRetryBtnH = 20;
        guardRetryBtnX = cx + (cardW - guardRetryBtnW) / 2;
        guardRetryBtnY = cy + 44;
        guardRetryTabKey = tabKey;
        boolean hover = isHovered(mouseX, mouseY, guardRetryBtnX, guardRetryBtnY, guardRetryBtnW, guardRetryBtnH);
        drawRoundedRect(guardRetryBtnX, guardRetryBtnY, guardRetryBtnW, guardRetryBtnH, 6,
                hover ? ClientThemeManager.getAccentWithAlpha(0.55F) : ClientThemeManager.getAccentWithAlpha(0.32F));
        Component retry = Component.literal("Retry Tab").withStyle(HudManager.getBoldStyle());
        guiGraphics.drawString(this.font, retry, guardRetryBtnX + (guardRetryBtnW - this.font.width(retry)) / 2, guardRetryBtnY + 6, 0xFFFFFFFF, false);
    }

    private void stepAnimationsAndScroll(float dt) {
        float scrollLerp = 1.0F - (float) Math.exp(-18.0F * dt);
        float pillSlideLerp = 1.0F - (float) Math.exp(-16.0F * dt);
        if (activeTopTabIndex >= 0 && activeTopTabIndex < TOP_TABS.length && topTabW[activeTopTabIndex] > 0) {
            float targetTX = topTabX[activeTopTabIndex];
            float targetTW = topTabW[activeTopTabIndex];
            if (topTabIndicatorX < 0.0F) {
                topTabIndicatorX = targetTX;
                topTabIndicatorW = targetTW;
            } else {
                topTabIndicatorX += (targetTX - topTabIndicatorX) * pillSlideLerp;
                topTabIndicatorW += (targetTW - topTabIndicatorW) * pillSlideLerp;
            }
        }
        if (activeCategoryIndex >= 0 && activeCategoryIndex < CATEGORY_PILLS.length && categoryPillW[activeCategoryIndex] > 0) {
            float targetCX = categoryPillX[activeCategoryIndex];
            float targetCW = categoryPillW[activeCategoryIndex];
            if (catPillIndicatorX < 0.0F) {
                catPillIndicatorX = targetCX;
                catPillIndicatorW = targetCW;
            } else {
                catPillIndicatorX += (targetCX - catPillIndicatorX) * pillSlideLerp;
                catPillIndicatorW += (targetCW - catPillIndicatorW) * pillSlideLerp;
            }
        }
        boolean scrollActive = draggingScrollbar
                || Math.abs(targetScrollOffset - scrollOffset) > 0.35F
                || (System.currentTimeMillis() - lastScrollActivityMs) < 900L;
        float targetSbAlpha = (maxScrollOffset > 1.0F && scrollActive) ? 1.0F : 0.0F;
        scrollbarFadeAnim += (targetSbAlpha - scrollbarFadeAnim) * Mth.clamp(dt * 10.0F, 0.05F, 1.0F);
        if (Math.abs(targetScrollOffset - scrollOffset) > 0.1F) {
            scrollOffset += (targetScrollOffset - scrollOffset) * scrollLerp;
        } else {
            scrollOffset = targetScrollOffset;
        }
        if (Math.abs(hudTargetScrollOffset - hudScrollOffset) > 0.1F) {
            hudScrollOffset += (hudTargetScrollOffset - hudScrollOffset) * scrollLerp;
        } else {
            hudScrollOffset = hudTargetScrollOffset;
        }
        if (Math.abs(friendTargetScrollOffset - friendScrollOffset) > 0.1F) {
            friendScrollOffset += (friendTargetScrollOffset - friendScrollOffset) * scrollLerp;
        } else {
            friendScrollOffset = friendTargetScrollOffset;
        }
        if (Math.abs(updaterTargetScrollOffset - updaterScrollOffset) > 0.1F) {
            updaterScrollOffset += (updaterTargetScrollOffset - updaterScrollOffset) * scrollLerp;
        } else {
            updaterScrollOffset = updaterTargetScrollOffset;
        }

        float toggleRate = Mth.clamp(dt / 0.15F, 0.04F, 0.35F);
        float expandStep = Mth.clamp(dt / 0.22F, 0.02F, 0.22F);
        float conditionalDrawerLerp = 1.0F - (float) Math.exp(-12.0F * dt);
        searchFocusAnim = Mth.clamp(searchFocusAnim + (searchFocused ? toggleRate : -toggleRate), 0.0F, 1.0F);

        for (int i = 0; i < filteredRowCount; i++) {
            CachedModuleRow row = filteredRows[i];
            float targetToggle = row.module.isEnabled() ? 1.0F : 0.0F;
            if (row.toggleAnim < targetToggle) {
                row.toggleAnim = Math.min(targetToggle, row.toggleAnim + toggleRate);
            } else if (row.toggleAnim > targetToggle) {
                row.toggleAnim = Math.max(targetToggle, row.toggleAnim - toggleRate);
            }

            float prevExpand = row.expandAnim;
            float targetExpand = row.expanded ? 1.0F : 0.0F;
            if (row.expandAnim < targetExpand) {
                row.expandAnim = Math.min(targetExpand, row.expandAnim + expandStep);
                layoutDirty = true;
            } else if (row.expandAnim > targetExpand) {
                row.expandAnim = Math.max(targetExpand, row.expandAnim - expandStep);
                layoutDirty = true;
            }

            int visCountNow = 0;
            if (row.expanded || row.expandAnim > 0.005F || row.animatedDrawerHeight > 0.5F) {
                for (int s = 0; s < row.settings.length; s++) {
                    CachedSettingEntry se = row.settings[s];
                    se.visible = se.setting.isVisible();
                    if (se.visible) {
                        visCountNow++;
                    }
                    if (se.type == 0 && se.setting instanceof BooleanSetting bs) {
                        Object raw = ((Setting<?>) bs).getValue();
                        float st = (raw instanceof Boolean b && b) ? 1.0F : 0.0F;
                        if (se.toggleAnim < st) {
                            se.toggleAnim = Math.min(st, se.toggleAnim + toggleRate);
                        } else if (se.toggleAnim > st) {
                            se.toggleAnim = Math.max(st, se.toggleAnim - toggleRate);
                        }
                    }
                }
            }
            row.cachedVisibleSettingCount = visCountNow;

            int effCardW = row.cachedColW > 0 ? row.cachedColW : (rowWidth >= 500 ? (rowWidth - 8) / 2 : rowWidth);
            float fullDrawerH = (float) computeFullDrawerHeightForRow(row, Math.max(120, effCardW - 8));
            // Smooth cubic ease-out on open / cubic ease-in-out on close
            float t = row.expandAnim;
            float easedExpand = t < 0.5F
                    ? (4.0F * t * t * t)
                    : (1.0F - (float) Math.pow(-2.0F * t + 2.0F, 3.0D) * 0.5F);
            float desiredDrawerH = fullDrawerH * easedExpand;

            if (prevExpand != row.expandAnim || !row.expanded) {
                if (Math.abs(desiredDrawerH - row.animatedDrawerHeight) > 0.15F) {
                    row.animatedDrawerHeight = desiredDrawerH;
                    layoutDirty = true;
                } else if (row.animatedDrawerHeight != desiredDrawerH) {
                    row.animatedDrawerHeight = desiredDrawerH;
                    layoutDirty = true;
                }
            } else if (Math.abs(desiredDrawerH - row.animatedDrawerHeight) > 0.25F) {
                // Smoothly adjust if a conditional setting appears/hides while already expanded
                row.animatedDrawerHeight += (desiredDrawerH - row.animatedDrawerHeight) * conditionalDrawerLerp;
                layoutDirty = true;
            } else if (row.animatedDrawerHeight != desiredDrawerH) {
                row.animatedDrawerHeight = desiredDrawerH;
                layoutDirty = true;
            }
        }
    }

    private void enqueueTopNavigationBar(float dt, int mouseX, int mouseY) {
        drawRoundedRect(navContainerX - 1, navContainerY - 1, navContainerW + 2, navContainerH + 2, 9, 0x24FFFFFF);
        drawRoundedRect(navContainerX, navContainerY, navContainerW, navContainerH, 8, COLOR_TOP_NAV_BG);
        if (topTabIndicatorW > 2.0F) {
            int ix = Math.round(topTabIndicatorX);
            int iw = Math.round(topTabIndicatorW);
            drawRoundedRect(ix - 1, navContainerY + 1, iw + 2, navContainerH - 2, 7, ClientThemeManager.getAccentWithAlpha(0.28F));
            drawRoundedRect(ix, navContainerY + 2, iw, navContainerH - 4, 6, ClientThemeManager.getAccentWithAlpha(0.20F));
            drawRoundedRect(ix + 8, navContainerY + navContainerH - 4, Math.max(6, iw - 16), 2, 1, ClientThemeManager.getAccentArgb());
        }

        float hoverStep = Mth.clamp(dt / 0.15F, 0.05F, 1.0F);
        int textY = navContainerY + (navContainerH - 8) / 2;
        for (int i = 0; i < TOP_TABS.length; i++) {
            int tx = topTabX[i];
            int tw = topTabW[i];
            boolean isActive = (i == activeTopTabIndex);
            boolean isHovered = isHovered(mouseX, mouseY, tx, navContainerY + 2, tw, navContainerH - 4);

            topTabHoverAnim[i] = Mth.clamp(topTabHoverAnim[i] + (isHovered ? hoverStep : -hoverStep), 0.0F, 1.0F);

            if (!isActive && topTabHoverAnim[i] > 0.01F) {
                int lerpedHoverBg = lerpColor(0x00222530, 0x88262A38, topTabHoverAnim[i]);
                drawRoundedRect(tx, navContainerY + 2, tw, navContainerH - 4, 5, lerpedHoverBg);
            }

            int textColor = isActive
                    ? COLOR_TEXT_BRIGHT_WHITE
                    : lerpColor(COLOR_TEXT_DIMMED_GRAY, COLOR_TEXT_BRIGHT_WHITE, topTabHoverAnim[i]);
            enqueueComponentText(topTabComponents[i], topTabTextX[i], textY, textColor);
        }
    }

    private void enqueueSubNavigationBar(float dt, int mouseX, int mouseY) {
        int searchRim = lerpColor(0x22FFFFFF, ClientThemeManager.getAccentWithAlpha(0.45F), searchFocusAnim);
        drawRoundedRect(searchBoxX - 1, searchBoxY - 1, searchBoxW + 2, searchBoxH + 2, SEARCH_BAR_RADIUS + 1, searchRim);
        int searchBg = lerpColor(COLOR_SEARCH_BG, COLOR_SEARCH_BG_FOCUSED, searchFocusAnim);
        drawRoundedRect(searchBoxX, searchBoxY, searchBoxW, searchBoxH, SEARCH_BAR_RADIUS, searchBg);

        // Left-aligned magnifying glass icon inside the 10px-radius search bar
        enqueueSearchMagnifierIcon(searchBoxX + 8, searchBoxY + 6, COLOR_TEXT_DIMMED_GRAY);

        String displaySearch;
        int searchTextCol;
        if (searchQuery.isEmpty() && !searchFocused) {
            displaySearch = "/ Search";
            searchTextCol = COLOR_TEXT_DIMMED_GRAY;
        } else {
            boolean blink = (System.currentTimeMillis() / 500L) % 2L == 0L;
            displaySearch = searchQuery + (searchFocused && blink ? "|" : "");
            searchTextCol = COLOR_TEXT_BRIGHT_WHITE;
        }
        if (!displaySearch.equals(lastRenderedSearchString)) {
            lastRenderedSearchString = displaySearch;
            cachedSearchDisplayComponent = Component.literal(displaySearch).withStyle(nunitoRegularStyle);
        }
        enqueueComponentText(cachedSearchDisplayComponent, searchBoxX + 22, searchBoxY + 7, searchTextCol);

        if (searchFocused || !searchQuery.isEmpty()) {
            boolean clearHover = isHovered(mouseX, mouseY, searchClearBtnX, searchBtnY, 14, 14);
            drawRoundedRect(searchClearBtnX, searchBtnY, 14, 14, 5, clearHover ? COLOR_BIND_BG_HOVER : 0xCC232632);
            enqueueComponentText(clearXComponent, searchClearBtnX + 4, searchBtnY + 3, clearHover ? COLOR_TEXT_BRIGHT_WHITE : COLOR_TEXT_DIMMED_GRAY);

            boolean bsHover = isHovered(mouseX, mouseY, searchBackspaceBtnX, searchBtnY, 16, 14);
            drawRoundedRect(searchBackspaceBtnX, searchBtnY, 16, 14, 5, bsHover ? COLOR_BIND_BG_HOVER : 0xCC232632);
            enqueueComponentText(backspaceLtComponent, searchBackspaceBtnX + 5, searchBtnY + 3, bsHover ? COLOR_TEXT_BRIGHT_WHITE : COLOR_TEXT_DIMMED_GRAY);
        }

        float hoverStep = Mth.clamp(dt / 0.15F, 0.05F, 1.0F);
        int pillTextY = searchBoxY + (searchBoxH - 8) / 2;
        if (catPillIndicatorW > 2.0F) {
            drawRoundedRect(Math.round(catPillIndicatorX), searchBoxY + 1, Math.round(catPillIndicatorW), searchBoxH - 2, CATEGORY_PILL_RADIUS, ClientThemeManager.getAccentArgb());
        }
        for (int i = 0; i < CATEGORY_PILLS.length; i++) {
            int px = categoryPillX[i];
            int pw = categoryPillW[i];
            if (px + pw > listRight) {
                break;
            }
            boolean isActive = (i == activeCategoryIndex);
            boolean isHovered = isHovered(mouseX, mouseY, px, searchBoxY + 1, pw, searchBoxH - 2);
            categoryPillHoverAnim[i] = Mth.clamp(categoryPillHoverAnim[i] + (isHovered ? hoverStep : -hoverStep), 0.0F, 1.0F);

            if (!isActive && categoryPillHoverAnim[i] > 0.01F) {
                int hoverPillBg = lerpColor(COLOR_PILL_INACTIVE_BG, COLOR_PILL_INACTIVE_HOVER, categoryPillHoverAnim[i]);
                drawRoundedRect(px, searchBoxY + 1, pw, searchBoxH - 2, CATEGORY_PILL_RADIUS, hoverPillBg);
            }

            int pillTextCol = isActive ? COLOR_PILL_ACTIVE_TEXT : COLOR_TEXT_BRIGHT_WHITE;
            enqueueComponentText(categoryPillComponents[i], categoryPillTextX[i], pillTextY, pillTextCol);
        }
    }

    private void enqueueScrollingModuleList(float dt, int mouseX, int mouseY) {
        int scrollInt = Math.round(scrollOffset);
        boolean mouseInsideViewport = isHovered(mouseX, mouseY, listLeft, listTop, listRight - listLeft, listHeight);
        int toggleW = TOGGLE_PILL_WIDTH;
        int toggleH = TOGGLE_PILL_HEIGHT;
        float hoverStep = Mth.clamp(dt / 0.14F, 0.05F, 1.0F);
        refreshBindConflictScan();
        int accentRgb = ClientThemeManager.getAccentRgb();
        int accentArgb = ClientThemeManager.getAccentArgb();

        for (int i = 0; i < filteredRowCount; i++) {
            CachedModuleRow row = filteredRows[i];
            int cardX = row.cachedColW > 0 ? row.cachedColX : listLeft;
            int cardW = row.cachedColW > 0 ? row.cachedColW : rowWidth;
            boolean compactCard = cardW < 340;
            int rowTop = listTop + row.cachedYOffset - scrollInt;
            int rowBottom = rowTop + row.cachedTotalHeight;

            if (rowBottom < listTop || rowTop > listBottom) {
                row.wasHoveredLastFrame = false;
                row.hoverAnim = Math.max(0.0F, row.hoverAnim - hoverStep);
                continue;
            }

            boolean rowHeaderHovered = mouseInsideViewport
                    && isHovered(mouseX, mouseY, cardX, rowTop, cardW, ROW_HEIGHT);

            if (rowHeaderHovered && !row.wasHoveredLastFrame) {
                SoundUtil.playHoverTick();
            }
            row.wasHoveredLastFrame = rowHeaderHovered;
            row.hoverAnim = Mth.clamp(row.hoverAnim + (rowHeaderHovered ? hoverStep : -hoverStep), 0.0F, 1.0F);

            boolean isEnabled = row.module.isEnabled();
            boolean isActionMacro = isActionMacroRow(row);

            // Frosted Client-Tab-matched card rim & obsidian-slate core
            int idleRim = lerpColor(0x20FFFFFF, (0x3A << 24) | accentRgb, isActionMacro ? 0.0F : row.toggleAnim * 0.65F);
            int cardRim = lerpColor(idleRim, 0x40FFFFFF, row.hoverAnim);
            drawRoundedRect(cardX - 1, rowTop - 1, cardW + 2, row.cachedTotalHeight + 2, ROW_AND_SEARCH_RADIUS + 1, cardRim);

            int cardBg = lerpColor(0xB811141C, 0xD2161B26, row.hoverAnim);
            drawRoundedRect(cardX, rowTop, cardW, row.cachedTotalHeight, ROW_AND_SEARCH_RADIUS, cardBg);
            // Removed redundant 3% sheen overdraw for 33% fewer card fills

            // Crisp 2px left accent bar when enabled
            if (row.toggleAnim > 0.02F && !isActionMacro) {
                int pillA = Mth.clamp(Math.round(row.toggleAnim * 255.0F), 0, 255);
                int indH = Math.max(12, Math.round((ROW_HEIGHT - 12) * row.toggleAnim));
                int indY = rowTop + (ROW_HEIGHT - indH) / 2;
                drawRoundedRect(cardX + 1, indY, 2, indH, 1, (pillA << 24) | accentRgb);
            }

            // Icon badge
            int iconBoxSize = compactCard ? 24 : 28;
            int iconBoxX = cardX + (compactCard ? 7 : 8);
            int iconBoxY = rowTop + (ROW_HEIGHT - iconBoxSize) / 2;
            int iconBoxBg = lerpColor(COLOR_ICON_BOX_BG, COLOR_ICON_BOX_HOVER_BG, row.hoverAnim);
            drawRoundedRect(iconBoxX, iconBoxY, iconBoxSize, iconBoxSize, compactCard ? 6 : ICON_BOX_RADIUS, iconBoxBg);
            int iconFg = isEnabled ? accentArgb : COLOR_TEXT_OFF_SLATE;
            enqueueCategoryIcon(row.categoryPillIndex, iconBoxX + (iconBoxSize - 14) / 2, iconBoxY + (iconBoxSize - 14) / 2, iconFg);

            // Right-side controls anchored to cardX + cardW
            int toggleX = cardX + cardW - toggleW - (compactCard ? 8 : 12);
            int rowChevronX = isActionMacro ? (cardX + cardW - 16) : (toggleX - (compactCard ? 11 : 14));
            int chevronY = rowTop + (ROW_HEIGHT - 8) / 2;
            enqueueComponentText(
                    row.expanded ? chevronExpandedComponent : chevronCollapsedComponent,
                    rowChevronX,
                    chevronY,
                    row.expanded ? accentArgb : COLOR_TEXT_DIMMED_GRAY
            );

            refreshModuleBindLabelIfNeeded(row, false);
            boolean isBindingThis = (bindingRow == row);
            Component bindComp = isBindingThis ? bindDotsComponent : row.cachedBindComponent;
            int bindPillW = isBindingThis ? 26 : row.cachedBindPillWidth;
            int bindPillH = 15;
            int bindPillX = rowChevronX - bindPillW - (compactCard ? 5 : 8);
            int bindPillY = rowTop + (ROW_HEIGHT - bindPillH) / 2;
            boolean bindHovered = mouseInsideViewport && isHovered(mouseX, mouseY, bindPillX, bindPillY, bindPillW, bindPillH);
            row.bindHoverAnim = Mth.clamp(row.bindHoverAnim + (bindHovered ? hoverStep : -hoverStep), 0.0F, 1.0F);

            if (isBindingThis) {
                float bindPulse = 0.28F + 0.24F * (float) Math.sin(System.currentTimeMillis() * 0.008D);
                drawRoundedRect(bindPillX - 1, bindPillY - 1, bindPillW + 2, bindPillH + 2, 7,
                        ClientThemeManager.getAccentWithAlpha(bindPulse));
            }
            int bindBg = isBindingThis ? COLOR_BIND_LISTENING : lerpColor(COLOR_BIND_BG, COLOR_BIND_BG_HOVER, row.bindHoverAnim);
            int effBindForRim = resolveEffectiveBindKey(row);
            boolean hasValidBind = effBindForRim != -1 && effBindForRim != 0 && effBindForRim != GLFW.GLFW_KEY_UNKNOWN;
            boolean isHoldBind = hasValidBind && BindModeManager.isHoldMode(row.name);
            boolean hasConflictBind = !isBindingThis && hasValidBind && BindModeManager.hasKeyConflict(effBindForRim);
            if (hasConflictBind) {
                drawRoundedRect(bindPillX - 1, bindPillY - 1, bindPillW + 2, bindPillH + 2, 7, 0xB8FFA726);
                drawRoundedRect(bindPillX, bindPillY, bindPillW, bindPillH, 6, 0xEB151924);
            } else if (!isBindingThis && isHoldBind) {
                drawRoundedRect(bindPillX - 1, bindPillY - 1, bindPillW + 2, bindPillH + 2, 7, ClientThemeManager.getAccentWithAlpha(0.50F));
                drawRoundedRect(bindPillX, bindPillY, bindPillW, bindPillH, 6, 0xEB151924);
            }
            drawRoundedRect(bindPillX, bindPillY, bindPillW, bindPillH, 6, bindBg);
            int bindTextW = isBindingThis ? 12 : row.cachedBindTextWidth;
            int bindTextCol = isBindingThis
                    ? COLOR_TEXT_BRIGHT_WHITE
                    : (hasConflictBind ? 0xFFFFCC80 : COLOR_TEXT_DIMMED_GRAY);
            enqueueComponentText(bindComp, bindPillX + (bindPillW - bindTextW) / 2, bindPillY + 4, bindTextCol);

            // Crisp 7x7 vector ★ Favorite button
            boolean isFav = attrium.ru.manager.ModuleFavoritesManager.isFavorite(row.name);
            int starPillW = 15;
            int starPillH = 15;
            int starPillX = bindPillX - starPillW - 6;
            int starPillY = bindPillY;
            boolean starHov = mouseInsideViewport && isHovered(mouseX, mouseY, starPillX, starPillY, starPillW, starPillH);
            drawRoundedRect(starPillX, starPillY, starPillW, starPillH, 5,
                    isFav ? 0x33FBBF24 : (starHov ? 0x26FFFFFF : 0x14FFFFFF));
            enqueueVectorStarIcon(starPillX + 4, starPillY + 4,
                    isFav ? 0xFFFBBF24 : (starHov ? 0xFFE2E8F0 : 0x8894A3B8));

            // Title (+ description only in 1-column wide mode so 2-column stays super crisp)
            int textStartX = iconBoxX + iconBoxSize + (compactCard ? 7 : 10);
            int titleColor = lerpColor(COLOR_TEXT_OFF_SLATE, COLOR_TEXT_BRIGHT_WHITE, isActionMacro ? 1.0F : row.toggleAnim);
            if (compactCard) {
                enqueueComponentText(row.nunitoTitle, textStartX, rowTop + (ROW_HEIGHT - 8) / 2, titleColor);
            } else {
                enqueueComponentText(row.nunitoTitle, textStartX, rowTop + 9, titleColor);
                enqueueComponentText(row.nunitoRegularDesc, textStartX, rowTop + 24, COLOR_TEXT_DESC_PREMIUM);
            }

            if (!isActionMacro) {
                int toggleY = rowTop + (ROW_HEIGHT - toggleH) / 2;
                enqueueIosPillToggleSwitch(toggleX, toggleY, toggleW, toggleH, row.toggleAnim);
            }

            if (row.expandAnim > 0.02F && row.cachedVisibleSettingCount > 0) {
                enqueueModuleSettingsDrawer(row, cardX + 4, rowTop + ROW_HEIGHT, cardW - 8, mouseX, mouseY, mouseInsideViewport);
            }
        }
    }

    private void enqueueModuleSettingsDrawer(
            CachedModuleRow row,
            int drawerX,
            int drawerY,
            int drawerW,
            int mouseX,
            int mouseY,
            boolean mouseInsideViewport
    ) {
        int drawerH = row.cachedTotalHeight - ROW_HEIGHT;
        if (drawerH <= 4) {
            return;
        }

        drawRoundedRect(drawerX, drawerY, drawerW, drawerH - 3, 7, COLOR_DRAWER_BG);
        drawRoundedRect(drawerX, drawerY, 2, drawerH - 3, 1, ClientThemeManager.getAccentArgb());
        drawRoundedRect(drawerX + 8, drawerY, Math.max(4, drawerW - 16), 1, 0, 0x16FFFFFF);

        int slideOffset = Math.round((1.0F - row.expandAnim) * 5.0F);
        int curY = drawerY + 5 - slideOffset;
        int maxVisibleBottom = drawerY + drawerH - 3;
        for (int i = 0; i < row.settings.length; i++) {
            CachedSettingEntry se = row.settings[i];
            if (!se.visible) {
                continue;
            }
            int rowH = computeSettingRowHeight(se, drawerW);
            if (curY + Math.min(12, rowH / 2) > maxVisibleBottom) {
                break;
            }
            if (curY >= drawerY - 2) {
                enqueueSingleSettingRow(se, drawerX, curY, drawerW, mouseX, mouseY, mouseInsideViewport);
            }
            curY += rowH;
        }
    }

    private void enqueueSingleSettingRow(
            CachedSettingEntry se,
            int drawerX,
            int curY,
            int drawerW,
            int mouseX,
            int mouseY,
            boolean mouseInsideViewport
    ) {
        int rowH = computeSettingRowHeight(se, drawerW);
        boolean stacked = rowH > SETTING_ROW_HEIGHT;
        int labelX = drawerX + 14;
        int labelY = stacked ? (curY + 4) : (curY + (SETTING_ROW_HEIGHT - 8) / 2);
        enqueueComponentText(se.nameComponent, labelX, labelY, 0xFFD4D7E2);

        switch (se.type) {
            case 0 -> {
                int swW = TOGGLE_PILL_WIDTH;
                int swH = TOGGLE_PILL_HEIGHT;
                int swX = drawerX + drawerW - swW - 14;
                int swY = curY + (SETTING_ROW_HEIGHT - swH) / 2;
                enqueueIosPillToggleSwitch(swX, swY, swW, swH, se.toggleAnim);
            }
            case 1 -> {
                NumberSetting ns = (NumberSetting) se.setting;
                double val = ns.getValue();
                double min = ns.getMin();
                double max = ns.getMax();
                double ratio = max > min ? Mth.clamp((val - min) / (max - min), 0.0D, 1.0D) : 0.0D;

                updateCachedSliderStringIfNeeded(se);
                int trackH = 4;
                int trackW;
                int trackX;
                int trackY;
                if (stacked) {
                    trackW = Math.max(60, drawerW - 28);
                    trackX = labelX;
                    trackY = curY + 23;
                    int valStrX = drawerX + drawerW - 14 - se.cachedValueTextWidth;
                    enqueueComponentText(se.cachedValueComponent, valStrX, labelY, COLOR_TEXT_DIMMED_GRAY);
                } else {
                    trackW = Mth.clamp(drawerW - se.cachedNameWidth - 68, 64, 120);
                    trackX = drawerX + drawerW - trackW - 14;
                    trackY = curY + (SETTING_ROW_HEIGHT - trackH) / 2;
                    int valStrX = trackX - se.cachedValueTextWidth - 8;
                    enqueueComponentText(se.cachedValueComponent, valStrX, labelY, COLOR_TEXT_DIMMED_GRAY);
                }

                drawRoundedRect(trackX, trackY, trackW, trackH, 2, COLOR_TOGGLE_OFF_BG);
                int fillW = Math.max(2, (int) Math.round(trackW * ratio));
                drawRoundedRect(trackX, trackY, fillW, trackH, 2, ClientThemeManager.getAccentArgb());

                int knobX = trackX + fillW - 4;
                int knobY = trackY - 2;
                drawRoundedRect(knobX, knobY, 8, 8, 4, COLOR_TOGGLE_KNOB_ON);

                if (activeDraggingSliderEntry == se) {
                    activeSliderTrackX = trackX;
                    activeSliderTrackW = trackW;
                }
            }
            case 2 -> {
                ModeSetting ms = (ModeSetting) se.setting;
                String currentMode = ms.getValue();
                int gap = 3;
                if (!stacked) {
                    int rightEdge = drawerX + drawerW - 14;
                    for (int m = se.modeOptions.length - 1; m >= 0; m--) {
                        String modeLabel = se.modeOptions[m];
                        int pw = se.modePillWidths[m];
                        int px = rightEdge - pw;
                        int py = curY + 4;
                        boolean selected = modeLabel.equalsIgnoreCase(currentMode);
                        boolean hovered = mouseInsideViewport && isHovered(mouseX, mouseY, px, py, pw, 18);
                        int bg = selected ? ClientThemeManager.getAccentWithAlpha(0.36F) : (hovered ? COLOR_BIND_BG_HOVER : COLOR_BIND_BG);
                        int fg = selected ? COLOR_TEXT_BRIGHT_WHITE : (hovered ? 0xFFE2E8F0 : COLOR_TEXT_DIMMED_GRAY);
                        drawRoundedRect(px, py, pw, 18, 4, bg);
                        enqueueComponentText(se.modeOptionComponents[m], px + 6, py + 5, fg);
                        rightEdge = px - gap;
                    }
                } else {
                    int wrapAvail = Math.max(64, drawerW - 28);
                    int maxRight = labelX + wrapAvail;
                    int px = labelX;
                    int py = curY + 19;
                    for (int m = 0; m < se.modeOptions.length; m++) {
                        String modeLabel = se.modeOptions[m];
                        int pw = Math.min(wrapAvail, Math.max(24, se.modePillWidths[m]));
                        if (px > labelX && px + pw > maxRight) {
                            px = labelX;
                            py += 20;
                        }
                        boolean selected = modeLabel.equalsIgnoreCase(currentMode);
                        boolean hovered = mouseInsideViewport && isHovered(mouseX, mouseY, px, py, pw, 17);
                        int bg = selected ? ClientThemeManager.getAccentWithAlpha(0.36F) : (hovered ? COLOR_BIND_BG_HOVER : COLOR_BIND_BG);
                        int fg = selected ? COLOR_TEXT_BRIGHT_WHITE : (hovered ? 0xFFE2E8F0 : COLOR_TEXT_DIMMED_GRAY);
                        drawRoundedRect(px, py, pw, 17, 4, bg);
                        enqueueComponentText(se.modeOptionComponents[m], px + 6, py + 4, fg);
                        px += pw + gap;
                    }
                }
            }
            case 3 -> {
                MultiModeSetting mms = (MultiModeSetting) se.setting;
                int gap = 3;
                if (!stacked) {
                    int rightEdge = drawerX + drawerW - 14;
                    for (int m = se.modeOptions.length - 1; m >= 0; m--) {
                        String opt = se.modeOptions[m];
                        int pw = se.modePillWidths[m];
                        int px = rightEdge - pw;
                        int py = curY + 4;
                        boolean selected = mms.isSelected(opt);
                        boolean hovered = mouseInsideViewport && isHovered(mouseX, mouseY, px, py, pw, 18);
                        int bg = selected ? COLOR_PILL_ACTIVE_BG : (hovered ? COLOR_BIND_BG_HOVER : COLOR_BIND_BG);
                        int fg = selected ? COLOR_PILL_ACTIVE_TEXT : COLOR_TEXT_DIMMED_GRAY;
                        drawRoundedRect(px, py, pw, 18, 4, bg);
                        enqueueComponentText(se.modeOptionComponents[m], px + 5, py + 5, fg);
                        rightEdge = px - gap;
                    }
                } else {
                    int wrapAvail = Math.max(64, drawerW - 28);
                    int maxRight = labelX + wrapAvail;
                    int px = labelX;
                    int py = curY + 19;
                    for (int m = 0; m < se.modeOptions.length; m++) {
                        String opt = se.modeOptions[m];
                        int pw = Math.min(wrapAvail, Math.max(24, se.modePillWidths[m]));
                        if (px > labelX && px + pw > maxRight) {
                            px = labelX;
                            py += 20;
                        }
                        boolean selected = mms.isSelected(opt);
                        boolean hovered = mouseInsideViewport && isHovered(mouseX, mouseY, px, py, pw, 17);
                        int bg = selected ? COLOR_PILL_ACTIVE_BG : (hovered ? COLOR_BIND_BG_HOVER : COLOR_BIND_BG);
                        int fg = selected ? COLOR_PILL_ACTIVE_TEXT : COLOR_TEXT_DIMMED_GRAY;
                        drawRoundedRect(px, py, pw, 17, 4, bg);
                        enqueueComponentText(se.modeOptionComponents[m], px + 5, py + 4, fg);
                        px += pw + gap;
                    }
                }
            }
            case 4 -> {
                StringSetting ss = (StringSetting) se.setting;
                boolean focused = (activeStringSettingEntry == se);
                int boxH = 18;
                int boxW = stacked ? Math.max(72, drawerW - 28) : Mth.clamp(drawerW - se.cachedNameWidth - 34, 84, 132);
                int boxX = stacked ? labelX : (drawerX + drawerW - boxW - 14);
                int boxY = stacked ? (curY + 19) : (curY + 4);
                boolean hovered = mouseInsideViewport && isHovered(mouseX, mouseY, boxX, boxY, boxW, boxH);
                int bg = focused ? COLOR_SEARCH_BG_FOCUSED : (hovered ? COLOR_BIND_BG_HOVER : COLOR_BIND_BG);
                if (focused) {
                    drawRoundedRect(boxX - 1, boxY - 1, boxW + 2, boxH + 2, 5, ClientThemeManager.getAccentWithAlpha(0.55F));
                }
                drawRoundedRect(boxX, boxY, boxW, boxH, 4, bg);
                String rawVal = ss.getValue() != null ? ss.getValue() : "";
                boolean blink = focused && ((System.currentTimeMillis() / 500L) % 2L == 0L);
                String disp = rawVal.isEmpty() && !focused ? "Type name..." : (rawVal + (blink ? "|" : ""));
                int maxChars = Math.max(10, (boxW - 12) / 6);
                if (disp.length() > maxChars) {
                    disp = disp.substring(disp.length() - maxChars);
                }
                int fg = rawVal.isEmpty() && !focused ? COLOR_TEXT_DIMMED_GRAY : COLOR_TEXT_BRIGHT_WHITE;
                enqueueComponentText(Component.literal(disp).withStyle(nunitoRegularStyle), boxX + 6, boxY + 5, fg);
            }
            case 5 -> {
                RangeSetting rs = (RangeSetting) se.setting;
                double minLim = rs.getMinLimit();
                double maxLim = rs.getMaxLimit();
                double span = Math.max(1.0E-6D, maxLim - minLim);
                double loRatio = Mth.clamp((rs.getLowValue() - minLim) / span, 0.0D, 1.0D);
                double hiRatio = Mth.clamp((rs.getHighValue() - minLim) / span, 0.0D, 1.0D);

                updateCachedRangeStringIfNeeded(se);
                int valStrX = drawerX + drawerW - 14 - se.cachedValueTextWidth;
                enqueueComponentText(se.cachedValueComponent, valStrX, labelY, ClientThemeManager.getAccentArgb());

                int trackW = Math.max(80, drawerW - 28);
                int trackX = labelX;
                int trackY = curY + 23;
                int trackH = 4;

                int minCenter = trackX + 4;
                int maxCenter = trackX + trackW - 4;
                int lowCenterX = Mth.clamp(trackX + (int) Math.round(trackW * loRatio), minCenter, maxCenter - 8);
                int highCenterX = Mth.clamp(trackX + (int) Math.round(trackW * hiRatio), minCenter + 8, maxCenter);
                if (highCenterX - lowCenterX < 8) {
                    int mid = (lowCenterX + highCenterX) / 2;
                    lowCenterX = Mth.clamp(mid - 4, minCenter, maxCenter - 8);
                    highCenterX = lowCenterX + 8;
                }

                // Full background track + accent active segment strictly between the two thumbs
                drawRoundedRect(trackX, trackY, trackW, trackH, 2, COLOR_TOGGLE_OFF_BG);
                drawRoundedRect(lowCenterX, trackY, Math.max(2, highCenterX - lowCenterX), trackH, 2, ClientThemeManager.getAccentArgb());

                // Left thumb (O)
                if (activeDraggingRangeEntry == se && activeDraggingRangeThumb == 0) {
                    drawRoundedRect(lowCenterX - 5, trackY - 3, 10, 10, 5, ClientThemeManager.getAccentWithAlpha(0.45F));
                }
                drawRoundedRect(lowCenterX - 4, trackY - 2, 8, 8, 4, COLOR_TOGGLE_KNOB_ON);

                // Right thumb (O)
                if (activeDraggingRangeEntry == se && activeDraggingRangeThumb == 1) {
                    drawRoundedRect(highCenterX - 5, trackY - 3, 10, 10, 5, ClientThemeManager.getAccentWithAlpha(0.45F));
                }
                drawRoundedRect(highCenterX - 4, trackY - 2, 8, 8, 4, COLOR_TOGGLE_KNOB_ON);

                if (activeDraggingRangeEntry == se) {
                    activeRangeTrackX = trackX;
                    activeRangeTrackW = trackW;
                }
            }
        }
    }

    private static Method cachedFaceDrawMethod = null;
    private static boolean faceDrawReflectionInit = false;

    private void enqueueFriendsTopInputBar(int mouseX, int mouseY) {
        int barY = winY + 42;
        int barH = 22;

        String bindLabelStr;
        if (listeningForFriendBind) {
            bindLabelStr = "Bind: [...]";
        } else {
            int fKey = FriendManager.getFriendBindKey();
            bindLabelStr = "Bind: [" + formatBoundKeyDisplayName(fKey) + "]";
        }
        Component bindComp = Component.literal(bindLabelStr).withStyle(nunitoRegularStyle);
        int bindLabelW = this.font.width(bindComp);
        friendBindBtnW = Math.max(68, bindLabelW + 16);
        friendBindBtnH = barH;
        friendBindBtnX = listRight - friendBindBtnW;
        friendBindBtnY = barY;

        Component addComp = Component.literal("Add").withStyle(nunitoRegularStyle);
        int addLabelW = this.font.width(addComp);
        friendAddBtnW = Math.max(44, addLabelW + 18);
        friendAddBtnH = barH;
        friendAddBtnX = friendBindBtnX - friendAddBtnW - 6;
        friendAddBtnY = barY;

        friendInputBoxX = listLeft;
        friendInputBoxY = barY;
        friendInputBoxW = Math.max(120, friendAddBtnX - friendInputBoxX - 6);
        friendInputBoxH = barH;

        int inputBg = friendInputFocused ? COLOR_SEARCH_BG_FOCUSED : COLOR_SEARCH_BG;
        drawRoundedRect(friendInputBoxX, friendInputBoxY, friendInputBoxW, friendInputBoxH, SEARCH_BAR_RADIUS, inputBg);

        String displayInput;
        int inputTextCol;
        if (friendInputText.isEmpty() && !friendInputFocused) {
            displayInput = "Enter username...";
            inputTextCol = COLOR_TEXT_DIMMED_GRAY;
        } else {
            boolean blink = (System.currentTimeMillis() / 500L) % 2L == 0L;
            displayInput = friendInputText + (friendInputFocused && blink ? "|" : "");
            inputTextCol = COLOR_TEXT_BRIGHT_WHITE;
        }
        if (!displayInput.equals(lastRenderedFriendInputString)) {
            lastRenderedFriendInputString = displayInput;
            cachedFriendInputComponent = Component.literal(displayInput).withStyle(nunitoRegularStyle);
        }
        enqueueComponentText(cachedFriendInputComponent, friendInputBoxX + 10, friendInputBoxY + 7, inputTextCol);

        boolean addHover = isHovered(mouseX, mouseY, friendAddBtnX, friendAddBtnY, friendAddBtnW, friendAddBtnH);
        int addBg = addHover ? 0xFFE2E6F5 : COLOR_PILL_ACTIVE_BG;
        drawRoundedRect(friendAddBtnX, friendAddBtnY, friendAddBtnW, friendAddBtnH, CATEGORY_PILL_RADIUS, addBg);
        enqueueComponentText(
                addComp,
                friendAddBtnX + (friendAddBtnW - addLabelW) / 2,
                friendAddBtnY + 7,
                COLOR_PILL_ACTIVE_TEXT
        );

        boolean bindHover = isHovered(mouseX, mouseY, friendBindBtnX, friendBindBtnY, friendBindBtnW, friendBindBtnH);
        int bindBg = listeningForFriendBind
                ? COLOR_BIND_LISTENING
                : (bindHover ? COLOR_BIND_BG_HOVER : COLOR_BIND_BG);
        drawRoundedRect(friendBindBtnX, friendBindBtnY, friendBindBtnW, friendBindBtnH, CATEGORY_PILL_RADIUS, bindBg);
        enqueueComponentText(
                bindComp,
                friendBindBtnX + (friendBindBtnW - bindLabelW) / 2,
                friendBindBtnY + 7,
                listeningForFriendBind ? COLOR_TEXT_BRIGHT_WHITE : COLOR_TEXT_DIMMED_GRAY
        );
    }

    private void renderFriendsListPanel(GuiGraphics guiGraphics, float dt, int mouseX, int mouseY) {
        List<FriendRecord> friends = FriendManager.getSortedFriends();
        int friendRowH = 40;
        int totalH = friends.size() * friendRowH;
        friendMaxScrollOffset = Math.max(0.0F, (float) (totalH - listHeight));
        friendTargetScrollOffset = Mth.clamp(friendTargetScrollOffset, 0.0F, friendMaxScrollOffset);
        friendScrollOffset = Mth.clamp(friendScrollOffset, 0.0F, friendMaxScrollOffset);

        if (friends.isEmpty()) {
            Component emptyComp = Component.literal("No friends added yet. Enter a username above or use Bind in-game.")
                    .withStyle(nunitoRegularStyle);
            int ew = this.font.width(emptyComp);
            enqueueComponentText(emptyComp, winX + (winW - ew) / 2, listTop + listHeight / 2 - 6, COLOR_TEXT_DIMMED_GRAY);
            flushBatchedRenderPasses(guiGraphics);
            return;
        }

        int scrollInt = Math.round(friendScrollOffset);
        boolean mouseInside = isHovered(mouseX, mouseY, listLeft, listTop, listRight - listLeft, listHeight);
        Component removeXComp = Component.literal("X").withStyle(nunitoRegularStyle);
        int removeXW = this.font.width(removeXComp);

        for (int i = 0; i < friends.size(); i++) {
            FriendRecord rec = friends.get(i);
            int rowTop = listTop + i * friendRowH - scrollInt;
            int rowBottom = rowTop + friendRowH;
            if (rowBottom < listTop || rowTop > listBottom) {
                continue;
            }

            boolean rowHovered = mouseInside && isHovered(mouseX, mouseY, listLeft, rowTop, rowWidth, friendRowH);
            if (rowHovered) {
                drawRoundedRect(listLeft, rowTop, rowWidth, friendRowH, ROW_AND_SEARCH_RADIUS, COLOR_ROW_HOVER_BG);
            }

            int avatarSize = 24;
            int avatarX = listLeft + 10;
            int avatarY = rowTop + (friendRowH - avatarSize) / 2;
            drawRoundedRect(avatarX - 1, avatarY - 1, avatarSize + 2, avatarSize + 2, 6, COLOR_ICON_BOX_BG);

            int textX = avatarX + avatarSize + 10;
            Component nameComp = Component.literal(rec.username).withStyle(nunitoRegularStyle);
            enqueueComponentText(nameComp, textX, rowTop + 9, COLOR_TEXT_BRIGHT_WHITE);

            String subText = (!rec.alias.isEmpty() && !rec.alias.equalsIgnoreCase(rec.username))
                    ? ("Alias: " + rec.alias + "  •  UUID Verified")
                    : "Ally Whitelisted  •  UUID Verified";
            Component subComp = Component.literal(subText).withStyle(nunitoRegularStyle);
            enqueueComponentText(subComp, textX, rowTop + 22, 0xFF00FFCC);

            int remW = 28;
            int remH = 18;
            int remX = listLeft + rowWidth - remW - 10;
            int remY = rowTop + (friendRowH - remH) / 2;
            boolean remHover = mouseInside && isHovered(mouseX, mouseY, remX, remY, remW, remH);
            int remBg = remHover ? 0xEE9E2A3B : COLOR_BIND_BG;
            int remFg = remHover ? COLOR_TEXT_BRIGHT_WHITE : COLOR_TEXT_DIMMED_GRAY;
            drawRoundedRect(remX, remY, remW, remH, 5, remBg);
            enqueueComponentText(removeXComp, remX + (remW - removeXW) / 2, remY + 5, remFg);
        }

        flushBatchedRenderPasses(guiGraphics);

        for (int i = 0; i < friends.size(); i++) {
            FriendRecord rec = friends.get(i);
            int rowTop = listTop + i * friendRowH - scrollInt;
            int rowBottom = rowTop + friendRowH;
            if (rowBottom < listTop || rowTop > listBottom) {
                continue;
            }
            int avatarSize = 24;
            int avatarX = listLeft + 10;
            int avatarY = rowTop + (friendRowH - avatarSize) / 2;
            drawFriendAvatar(guiGraphics, rec, avatarX, avatarY, avatarSize);
        }
    }

    private void drawFriendAvatar(GuiGraphics guiGraphics, FriendRecord rec, int x, int y, int size) {
        PlayerInfo info = FriendManager.resolveOnlineFriendPlayerInfo(rec.uuid, rec.username);
        if (info != null) {
            try {
                if (!faceDrawReflectionInit) {
                    faceDrawReflectionInit = true;
                    for (Method m : PlayerFaceRenderer.class.getDeclaredMethods()) {
                        Class<?>[] params = m.getParameterTypes();
                        if (params.length == 5
                                && params[0] == GuiGraphics.class
                                && params[2] == int.class
                                && params[3] == int.class
                                && params[4] == int.class) {
                            m.setAccessible(true);
                            cachedFaceDrawMethod = m;
                            break;
                        }
                    }
                }
                if (cachedFaceDrawMethod != null) {
                    Object skinObj = info.getSkin();
                    Class<?> skinParamType = cachedFaceDrawMethod.getParameterTypes()[1];
                    if (skinObj != null && skinParamType.isAssignableFrom(skinObj.getClass())) {
                        cachedFaceDrawMethod.invoke(null, guiGraphics, skinObj, x, y, size);
                        return;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        int seed = rec.username != null ? rec.username.toLowerCase(Locale.ROOT).hashCode() : 0;
        int baseHueCol = 0xFF243447 | ((seed & 0x3F) << 16) | (((seed >> 6) & 0x3F) << 8);
        guiGraphics.fill(x + 2, y + 2, x + size - 2, y + size - 2, baseHueCol);
        guiGraphics.fill(x + 5, y + 9, x + 9, y + 13, 0xFF00FFCC);
        guiGraphics.fill(x + size - 9, y + 9, x + size - 5, y + 13, 0xFF00FFCC);
        guiGraphics.fill(x + 7, y + size - 7, x + size - 7, y + size - 5, 0xCCFFFFFF);
    }

    private void submitFriendInputNow() {
        String trimmed = friendInputText != null ? friendInputText.trim() : "";
        if (trimmed.isEmpty()) {
            return;
        }
        boolean added = FriendManager.addFriendByNameOrAliasInput(trimmed);
        friendInputText = "";
        lastRenderedFriendInputString = "";
        if (added) {
            saveConfigNow();
        }
        SoundUtil.playTogglePop(added);
    }

    private void enqueueClientAudioTabView(int mouseX, int mouseY) {
        int cardY = listTop + 10;
        int cardH = 68;
        drawRoundedRect(listLeft, cardY, rowWidth, cardH, ROW_AND_SEARCH_RADIUS, COLOR_ROW_ODD_BG);
        enqueueComponentText(clientAudioHeaderComponent, listLeft + 14, cardY + 10, COLOR_TEXT_BRIGHT_WHITE);

        if (clientTabUiVolumeEntry != null) {
            enqueueSingleSettingRow(
                    clientTabUiVolumeEntry,
                    listLeft,
                    cardY + 32,
                    rowWidth,
                    mouseX,
                    mouseY,
                    true
            );
        }
    }

    private void enqueueSecondaryTabView() {
        Component comp = cachedSecondaryTabComponents[activeTopTabIndex];
        int msgW = cachedSecondaryTabMessageWidths[activeTopTabIndex];
        int tx = winX + (winW - msgW) / 2;
        int ty = listTop + listHeight / 2 - 6;
        enqueueComponentText(comp, tx, ty, COLOR_TEXT_DIMMED_GRAY);
    }

    private void enqueueScrollbar() {
        int barX = listRight - 3;
        int barW = 3;
        drawRoundedRect(barX, listTop, barW, listHeight, 1, 0x55222530);

        float viewRatio = Mth.clamp((float) listHeight / (float) Math.max(listHeight, totalContentHeight), 0.12F, 1.0F);
        int thumbH = Math.max(24, Math.round(listHeight * viewRatio));
        float scrollProgress = maxScrollOffset > 0.0F ? (scrollOffset / maxScrollOffset) : 0.0F;
        int thumbY = listTop + Math.round((listHeight - thumbH) * scrollProgress);

        int thumbCol = draggingScrollbar ? COLOR_PILL_ACTIVE_BG : 0xAA7E8291;
        drawRoundedRect(barX, thumbY, barW, thumbH, 1, thumbCol);
    }

    private void enqueueIosPillToggleSwitch(
            int x,
            int y,
            int w,
            int h,
            float animProgress
    ) {
        float t = Mth.clamp(animProgress, 0.0F, 1.0F);
        // Smooth ease-out curve (zero elastic stretch / zero bounce)
        float eased = 1.0F - (1.0F - t) * (1.0F - t);
        int liveAccent = ClientThemeManager.getAccentArgb();
        int trackColor = lerpColor(COLOR_TOGGLE_OFF_BG, liveAccent, eased);
        drawRoundedRect(x, y, w, h, Math.max(4, h / 2), trackColor);

        int knobSize = Math.max(6, h - 4);
        int minKnobX = x + 2;
        int maxKnobX = x + w - knobSize - 2;
        int knobX = Math.round(Mth.lerp(eased, minKnobX, maxKnobX));
        int knobY = y + (h - knobSize) / 2;
        drawRoundedRect(knobX, knobY, knobSize, knobSize, knobSize / 2, 0xFFFFFFFF);
    }

    private void enqueueSearchMagnifierIcon(int ix, int iy, int color) {
        // 7x7 circular lens + 3px diagonal handle
        drawRoundedRect(ix, iy, 7, 7, 3, multiplyAlpha(color, 0.35F));
        enqueueBgQuad(ix + 2, iy + 1, ix + 5, iy + 2, color);
        enqueueBgQuad(ix + 2, iy + 5, ix + 5, iy + 6, color);
        enqueueBgQuad(ix + 1, iy + 2, ix + 2, iy + 5, color);
        enqueueBgQuad(ix + 5, iy + 2, ix + 6, iy + 5, color);
        enqueueBgQuad(ix + 6, iy + 6, ix + 8, iy + 8, color);
        enqueueBgQuad(ix + 7, iy + 7, ix + 9, iy + 9, color);
    }

    private void enqueueCategoryIcon(int categoryIndex, int ix, int iy, int color) {
        int dimColor = multiplyAlpha(color, 0.55F);
        switch (categoryIndex) {
            case 1 -> {
                // Combat: Crossed blade / crosshair emblem (14x14)
                enqueueBgQuad(ix + 6, iy + 1, ix + 8, iy + 13, color);
                enqueueBgQuad(ix + 1, iy + 6, ix + 13, iy + 8, color);
                drawRoundedRect(ix + 4, iy + 4, 6, 6, 3, dimColor);
            }
            case 2 -> {
                // Movement: Dual forward speed chevrons / wing (14x14)
                enqueueBgQuad(ix + 2, iy + 3, ix + 5, iy + 5, dimColor);
                enqueueBgQuad(ix + 4, iy + 5, ix + 7, iy + 9, color);
                enqueueBgQuad(ix + 2, iy + 9, ix + 5, iy + 11, dimColor);
                enqueueBgQuad(ix + 7, iy + 3, ix + 10, iy + 5, dimColor);
                enqueueBgQuad(ix + 9, iy + 5, ix + 12, iy + 9, color);
                enqueueBgQuad(ix + 7, iy + 9, ix + 10, iy + 11, dimColor);
            }
            case 3 -> {
                // Render / Visual: Eye / lens prism (14x14)
                drawRoundedRect(ix + 1, iy + 3, 12, 8, 4, dimColor);
                drawRoundedRect(ix + 5, iy + 5, 4, 4, 2, color);
            }
            case 4 -> {
                // Player: Head & shoulders silhouette (14x14)
                drawRoundedRect(ix + 4, iy + 1, 6, 6, 3, color);
                drawRoundedRect(ix + 2, iy + 8, 10, 5, 2, dimColor);
            }
            default -> {
                // Misc / Utility: 4-node module spark grid (14x14)
                drawRoundedRect(ix + 2, iy + 2, 4, 4, 2, color);
                drawRoundedRect(ix + 8, iy + 2, 4, 4, 2, dimColor);
                drawRoundedRect(ix + 2, iy + 8, 4, 4, 2, dimColor);
                drawRoundedRect(ix + 8, iy + 8, 4, 4, 2, color);
            }
        }
    }

    // =========================================================================
    // Type-Safe Keybind Resolution & Reflection Helpers
    // =========================================================================
    private static void initModuleKeyReflection() {
        if (moduleKeyReflectionInitialized) {
            return;
        }
        moduleKeyReflectionInitialized = true;
        try {
            for (Method m : Module.class.getDeclaredMethods()) {
                String n = m.getName().toLowerCase(Locale.ROOT);
                if (m.getParameterCount() == 0 && m.getReturnType() == int.class
                        && (n.contains("key") || n.contains("bind"))) {
                    m.setAccessible(true);
                    cachedModuleGetKeyMethod = m;
                    break;
                }
            }
            for (Method m : Module.class.getDeclaredMethods()) {
                String n = m.getName().toLowerCase(Locale.ROOT);
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == int.class
                        && (n.contains("key") || n.contains("bind"))) {
                    m.setAccessible(true);
                    cachedModuleSetKeyMethod = m;
                    break;
                }
            }
            for (Field f : Module.class.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == int.class) {
                    f.setAccessible(true);
                    cachedModuleKeyField = f;
                    String fn = f.getName().toLowerCase(Locale.ROOT);
                    if (fn.contains("key") || fn.contains("bind")) {
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isDedicatedKeybindSettingInstance(Setting<?> s) {
        if (s == null
                || s instanceof BooleanSetting
                || s instanceof NumberSetting
                || s instanceof ModeSetting
                || s instanceof MultiModeSetting
                || s instanceof StringSetting
                || s instanceof RangeSetting) {
            return false;
        }
        String clsName = s.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        return clsName.contains("bind") || clsName.contains("key");
    }

    private static int getModuleBindKey(Module mod) {
        if (mod == null) {
            return -1;
        }
        if (mod instanceof LungeHelper) {
            int macroKey = LungeHelper.getMacroBoundKey();
            if (macroKey != -1 && macroKey != 0 && macroKey != GLFW.GLFW_KEY_UNKNOWN) {
                return macroKey;
            }
        } else if ("ElytraHelper".equalsIgnoreCase(mod.getClass().getSimpleName()) || mod instanceof AutoPearlCatch) {
            int macroKey = invokeStaticMacroGetKey(mod);
            if (macroKey != -1 && macroKey != 0 && macroKey != GLFW.GLFW_KEY_UNKNOWN) {
                return macroKey;
            }
        }
        initModuleKeyReflection();
        try {
            if (cachedModuleGetKeyMethod != null) {
                Object val = cachedModuleGetKeyMethod.invoke(mod);
                if (val instanceof Number num) {
                    int k = num.intValue();
                    if (k != 0 && k != -1 && k != GLFW.GLFW_KEY_UNKNOWN) {
                        return k;
                    }
                }
            }
            if (cachedModuleKeyField != null) {
                int k = cachedModuleKeyField.getInt(mod);
                if (k != 0 && k != -1 && k != GLFW.GLFW_KEY_UNKNOWN) {
                    return k;
                }
            }
            List<Setting<?>> rawSettings = mod.getSettings();
            if (rawSettings != null) {
                for (int i = 0; i < rawSettings.size(); i++) {
                    Setting<?> s = rawSettings.get(i);
                    if (isDedicatedKeybindSettingInstance(s)) {
                        Object v = s.getValue();
                        if (v instanceof Integer k && k != 0 && k != -1 && k != GLFW.GLFW_KEY_UNKNOWN) {
                            return k;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static void setModuleBindKey(Module mod, int key) {
        if (mod == null) {
            return;
        }
        if (mod instanceof LungeHelper) {
            LungeHelper.setMacroBoundKey(key);
        } else if ("ElytraHelper".equalsIgnoreCase(mod.getClass().getSimpleName()) || mod instanceof AutoPearlCatch) {
            invokeStaticMacroSetKey(mod, key);
        }
        initModuleKeyReflection();
        try {
            if (cachedModuleSetKeyMethod != null) {
                cachedModuleSetKeyMethod.invoke(mod, key);
            }
            if (cachedModuleKeyField != null) {
                cachedModuleKeyField.setInt(mod, key);
            }
            List<Setting<?>> rawSettings = mod.getSettings();
            if (rawSettings != null) {
                for (int i = 0; i < rawSettings.size(); i++) {
                    Setting<?> s = rawSettings.get(i);
                    if (isDedicatedKeybindSettingInstance(s)) {
                        for (Method sm : s.getClass().getMethods()) {
                            if (sm.getParameterCount() == 1
                                    && (sm.getParameterTypes()[0] == int.class
                                    || sm.getParameterTypes()[0] == Integer.class)) {
                                try {
                                    sm.setAccessible(true);
                                    sm.invoke(s, key);
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private int resolveEffectiveBindKey(CachedModuleRow row) {
        if (row == null) {
            return -1;
        }
        if (row.boundKey == -1 && row.name != null) {
            Integer persisted = PERSISTENT_MODULE_BINDS.get(row.name.toLowerCase(Locale.ROOT));
            if (persisted != null && persisted != -1 && persisted != 0 && persisted != GLFW.GLFW_KEY_UNKNOWN) {
                row.boundKey = persisted;
                return row.boundKey;
            }
        }
        int modKey = getModuleBindKey(row.module);
        if (modKey != -1 && modKey != 0 && modKey != GLFW.GLFW_KEY_UNKNOWN && row.boundKey == -1) {
            row.boundKey = modKey;
        }
        return row.boundKey;
    }

    private void assignModuleBind(CachedModuleRow row, int newKey) {
        if (row == null) {
            return;
        }
        int normalized = (newKey == 0 || newKey == GLFW.GLFW_KEY_UNKNOWN) ? -1 : newKey;
        row.boundKey = normalized;
        if (row.name != null) {
            PERSISTENT_MODULE_BINDS.put(row.name.toLowerCase(Locale.ROOT), normalized);
        }
        if (isActionMacroRow(row)) {
            invokeStaticMacroSetKey(row.module, normalized);
        }
        setModuleBindKey(row.module, normalized);
        if ("ClickGUI".equalsIgnoreCase(row.name) || "ClickGui".equalsIgnoreCase(row.name)) {
            ClientThemeManager.setClickGuiKey(normalized);
            syncClickGuiKeyToBindings(ClientThemeManager.getClickGuiKey());
        }
        refreshModuleBindLabelIfNeeded(row, true);
        refreshBindConflictScan();
        saveConfigNow();
    }

    private static boolean isBindRelatedSetting(Setting<?> s, String sName) {
        if (s == null) {
            return false;
        }
        String clsName = s.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        if (clsName.contains("bind")) {
            return true;
        }
        if (sName != null) {
            String lower = sName.trim().toLowerCase(Locale.ROOT);
            return lower.equals("bind")
                    || lower.equals("keybind")
                    || lower.equals("key")
                    || lower.contains("bind");
        }
        return false;
    }

    private static double extractNumberSettingStep(NumberSetting ns) {
        if (ns == null) {
            return 0.1D;
        }
        double range = Math.max(0.0001D, ns.getMax() - ns.getMin());
        try {
            for (Method m : NumberSetting.class.getDeclaredMethods()) {
                String n = m.getName().toLowerCase(Locale.ROOT);
                if (m.getParameterCount() == 0
                        && (m.getReturnType() == double.class || m.getReturnType() == float.class || Number.class.isAssignableFrom(m.getReturnType()))
                        && (n.contains("step") || n.contains("inc"))) {
                    m.setAccessible(true);
                    Object v = m.invoke(ns);
                    if (v instanceof Number num) {
                        double d = num.doubleValue();
                        if (d > 0.0D && d <= range) {
                            return d;
                        }
                    }
                }
            }
            for (Field f : NumberSetting.class.getDeclaredFields()) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if ((f.getType() == double.class || f.getType() == float.class)
                        && (n.contains("step") || n.contains("inc"))) {
                    f.setAccessible(true);
                    double d = f.getDouble(ns);
                    if (d > 0.0D && d <= range) {
                        return d;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        String nameLower = ns.getName() != null ? ns.getName().toLowerCase(Locale.ROOT) : "";
        if (nameLower.contains("tick") || nameLower.contains("slot") || nameLower.contains("delay")
                || nameLower.contains("count") || nameLower.contains("fov") || nameLower.contains("cps")) {
            return 1.0D;
        }
        return range >= 50.0D ? 1.0D : 0.1D;
    }

    private static String[] extractMultiModeOptions(MultiModeSetting mms) {
        if (mms == null) {
            return new String[0];
        }
        try {
            for (Method m : MultiModeSetting.class.getDeclaredMethods()) {
                if (m.getParameterCount() == 0) {
                    m.setAccessible(true);
                    if (m.getReturnType() == String[].class) {
                        String[] arr = (String[]) m.invoke(mms);
                        if (arr != null && arr.length > 0) {
                            return arr;
                        }
                    } else if (Collection.class.isAssignableFrom(m.getReturnType())) {
                        Collection<?> col = (Collection<?>) m.invoke(mms);
                        if (col != null && !col.isEmpty()) {
                            List<String> out = new ArrayList<>(col.size());
                            for (Object o : col) {
                                if (o != null) {
                                    out.add(o.toString());
                                }
                            }
                            if (!out.isEmpty()) {
                                return out.toArray(new String[0]);
                            }
                        }
                    }
                }
            }
            for (Field f : MultiModeSetting.class.getDeclaredFields()) {
                f.setAccessible(true);
                Object val = f.get(mms);
                if (val instanceof String[] arr && arr.length > 0) {
                    return arr;
                }
                if (val instanceof Collection<?> col && !col.isEmpty()) {
                    List<String> out = new ArrayList<>(col.size());
                    for (Object o : col) {
                        if (o != null) {
                            out.add(o.toString());
                        }
                    }
                    if (!out.isEmpty()) {
                        return out.toArray(new String[0]);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return new String[0];
    }

    @SuppressWarnings("unchecked")
    private static void toggleMultiModeOption(MultiModeSetting mms, String opt) {
        if (mms == null || opt == null) {
            return;
        }
        try {
            for (Method m : MultiModeSetting.class.getDeclaredMethods()) {
                String n = m.getName().toLowerCase(Locale.ROOT);
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class
                        && !n.startsWith("is") && !n.startsWith("get") && !n.startsWith("has")
                        && (n.contains("toggle") || n.contains("click"))) {
                    m.setAccessible(true);
                    m.invoke(mms, opt);
                    return;
                }
                if (m.getParameterCount() == 2
                        && m.getParameterTypes()[0] == String.class
                        && m.getParameterTypes()[1] == boolean.class) {
                    m.setAccessible(true);
                    m.invoke(mms, opt, !mms.isSelected(opt));
                    return;
                }
            }
            Object rawVal = mms.getValue();
            if (rawVal instanceof Collection<?> col) {
                Collection<String> strCol = (Collection<String>) col;
                if (strCol.contains(opt)) {
                    strCol.remove(opt);
                } else {
                    strCol.add(opt);
                }
                return;
            }
            for (Field f : MultiModeSetting.class.getDeclaredFields()) {
                f.setAccessible(true);
                Object val = f.get(mms);
                if (val instanceof Collection<?> col) {
                    String[] allOpts = extractMultiModeOptions(mms);
                    if (col.size() == allOpts.length && col.contains(opt)) {
                        continue;
                    }
                    Collection<String> strCol = (Collection<String>) col;
                    if (strCol.contains(opt)) {
                        strCol.remove(opt);
                    } else {
                        strCol.add(opt);
                    }
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void rebuildModuleCacheFromRegistry() {
        List<Module> rawDiscovered = discoverClientModules();
        List<Module> discovered = new ArrayList<>(rawDiscovered.size() + 2);

        java.util.Set<String> seenModuleNames = new java.util.HashSet<>();
        boolean hasLungeHelper = false;
        boolean hasSilentAura = false;
        boolean hasAutoMace = false;
        boolean hasAutoElytra = false;
        for (int i = 0; i < rawDiscovered.size(); i++) {
            Module m = rawDiscovered.get(i);
            if (m == null) {
                continue;
            }
            String mName = m.getName() != null ? m.getName() : m.getClass().getSimpleName();
            String clsName = m.getClass().getSimpleName();
            // Hide legacy Aura / AuraModule / AutoLunge / AutoSpear duplicates
            if ("Aura".equalsIgnoreCase(mName) || "AuraModule".equalsIgnoreCase(mName)
                    || "AutoLunge".equalsIgnoreCase(clsName) || "AutoSpear".equalsIgnoreCase(clsName)
                    || "AutoLunge".equalsIgnoreCase(mName) || "AutoSpear".equalsIgnoreCase(mName)) {
                continue;
            }
            if (m instanceof LungeHelper || "LungeHelper".equalsIgnoreCase(mName)) {
                if (hasLungeHelper) {
                    continue;
                }
                hasLungeHelper = true;
            }
            if (m instanceof SilentAura || "SilentAura".equalsIgnoreCase(mName)) {
                if (hasSilentAura) {
                    continue;
                }
                hasSilentAura = true;
            }
            if (m instanceof MaceTarget || "AutoMace".equalsIgnoreCase(mName) || "MaceTarget".equalsIgnoreCase(mName)) {
                if (hasAutoMace) {
                    continue;
                }
                hasAutoMace = true;
            }
            if (m instanceof ElytraTarget || "AutoElytra".equalsIgnoreCase(mName) || "ElytraTarget".equalsIgnoreCase(mName)) {
                if (hasAutoElytra) {
                    continue;
                }
                hasAutoElytra = true;
            }
            String dedupKey = mName.trim().toLowerCase(Locale.ROOT);
            if (!seenModuleNames.add(dedupKey)) {
                continue;
            }
            discovered.add(m);
        }
        if (!hasSilentAura && seenModuleNames.add("silentaura")) {
            try {
                discovered.add(SilentAura.getInstance());
            } catch (Throwable ignored) {
            }
        }
        if (!hasLungeHelper && seenModuleNames.add("lungehelper")) {
            try {
                discovered.add(LungeHelper.getInstance());
            } catch (Throwable ignored) {
            }
        }
        if (!hasAutoMace && seenModuleNames.add("automace")) {
            try {
                MaceTarget mt = MaceTarget.getInstance() != null ? MaceTarget.getInstance() : new MaceTarget();
                discovered.add(mt);
            } catch (Throwable ignored) {
            }
        }
        if (!hasAutoElytra && seenModuleNames.add("autoelytra")) {
            try {
                ElytraTarget et = ElytraTarget.getInstance() != null ? ElytraTarget.getInstance() : new ElytraTarget();
                discovered.add(et);
            } catch (Throwable ignored) {
            }
        }

        discovered.sort(Comparator.comparing(m -> (m != null && m.getName() != null) ? m.getName().toLowerCase(Locale.ROOT) : ""));

        int total = discovered.size();
        allModuleRows = new CachedModuleRow[total];
        filteredRows = new CachedModuleRow[total];

        for (int i = 0; i < total; i++) {
            Module mod = discovered.get(i);
            String safeName = (mod.getName() != null && !mod.getName().isEmpty())
                    ? mod.getName()
                    : mod.getClass().getSimpleName();
            String safeDesc = extractModuleDescription(mod, safeName);
            int catIdx = (mod instanceof LungeHelper) ? 1 : mapCategoryToPillIndex(mod.getCategory());
            CachedSettingEntry[] settings = extractModuleSettings(mod, safeName);
            Integer persistedBind = PERSISTENT_MODULE_BINDS.get(safeName.toLowerCase(Locale.ROOT));
            int initialKey = (persistedBind != null) ? persistedBind : getModuleBindKey(mod);
            if (initialKey != -1 && initialKey != 0 && initialKey != GLFW.GLFW_KEY_UNKNOWN) {
                PERSISTENT_MODULE_BINDS.put(safeName.toLowerCase(Locale.ROOT), initialKey);
            }
            allModuleRows[i] = new CachedModuleRow(mod, safeName, safeDesc, catIdx, settings, initialKey);
        }
        loadConfigIfPresent();
        syncClickGuiKeyToBindings(ClientThemeManager.getClickGuiKey());
    }

    private List<Module> discoverClientModules() {
        List<Module> result = new ArrayList<>();
        String[] candidateRepoClasses = new String[]{
                "attrium.ru.Main",
                "attrium.ru.manager.Manager",
                "attrium.ru.api.module.ModuleRepository",
                "attrium.ru.api.module.ModuleManager",
                "attrium.ru.manager.ModuleManager"
        };

        for (String className : candidateRepoClasses) {
            try {
                Class<?> cls = Class.forName(className);
                extractModulesFromClassOrInstance(cls, null, result);
                if (!result.isEmpty()) {
                    return result;
                }
                for (Field f : cls.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        Object singleton = f.get(null);
                        if (singleton != null) {
                            extractModulesFromClassOrInstance(singleton.getClass(), singleton, result);
                            if (!result.isEmpty()) {
                                return result;
                            }
                        }
                    }
                }
                for (Method m : cls.getDeclaredMethods()) {
                    if (Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0
                            && (m.getName().equalsIgnoreCase("getInstance") || m.getName().equalsIgnoreCase("instance"))) {
                        m.setAccessible(true);
                        Object singleton = m.invoke(null);
                        if (singleton != null) {
                            extractModulesFromClassOrInstance(singleton.getClass(), singleton, result);
                            if (!result.isEmpty()) {
                                return result;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return result;
    }

    private void extractModulesFromClassOrInstance(Class<?> cls, Object instanceObj, List<Module> out) {
        if (cls == null) {
            return;
        }
        try {
            for (Field f : cls.getDeclaredFields()) {
                boolean isStatic = Modifier.isStatic(f.getModifiers());
                if (!isStatic && instanceObj == null) {
                    continue;
                }
                f.setAccessible(true);
                Object val = f.get(isStatic ? null : instanceObj);
                if (val == null) {
                    continue;
                }
                if (val instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Module) {
                    for (Object item : list) {
                        if (item instanceof Module mod && !out.contains(mod)) {
                            out.add(mod);
                        }
                    }
                    if (!out.isEmpty()) {
                        return;
                    }
                }
                String typeName = val.getClass().getSimpleName().toLowerCase(Locale.ROOT);
                if (typeName.contains("module") || typeName.contains("manager") || typeName.contains("repository")) {
                    extractModulesFromObjectDirect(val, out);
                    if (!out.isEmpty()) {
                        return;
                    }
                }
            }
            for (Method m : cls.getDeclaredMethods()) {
                boolean isStatic = Modifier.isStatic(m.getModifiers());
                if ((!isStatic && instanceObj == null) || m.getParameterCount() != 0) {
                    continue;
                }
                m.setAccessible(true);
                Object val = m.invoke(isStatic ? null : instanceObj);
                if (val instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Module) {
                    for (Object item : list) {
                        if (item instanceof Module mod && !out.contains(mod)) {
                            out.add(mod);
                        }
                    }
                    if (!out.isEmpty()) {
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void extractModulesFromObjectDirect(Object managerObj, List<Module> out) {
        Class<?> cls = managerObj.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object val = f.get(managerObj);
                    if (val instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Module) {
                        for (Object item : list) {
                            if (item instanceof Module mod && !out.contains(mod)) {
                                out.add(mod);
                            }
                        }
                        return;
                    }
                } catch (Throwable ignored) {
                }
            }
            cls = cls.getSuperclass();
        }
    }

    private String extractModuleDescription(Module mod, String fallbackName) {
        try {
            for (Method m : Module.class.getDeclaredMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType() == String.class
                        && !m.getName().equals("getName") && !m.getName().equals("toString")) {
                    m.setAccessible(true);
                    Object res = m.invoke(mod);
                    if (res instanceof String s && !s.isEmpty()) {
                        return s;
                    }
                }
            }
            for (Field f : Module.class.getDeclaredFields()) {
                if (f.getType() == String.class && !f.getName().equalsIgnoreCase("name")) {
                    f.setAccessible(true);
                    Object res = f.get(mod);
                    if (res instanceof String s && !s.isEmpty()) {
                        return s;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "Configure " + fallbackName + " module settings";
    }

    private CachedSettingEntry[] extractModuleSettings(Module mod, String modName) {
        List<CachedSettingEntry> list = new ArrayList<>();
        if (modName != null && (modName.toLowerCase(Locale.ROOT).contains("sound") || modName.toLowerCase(Locale.ROOT).contains("gui"))) {
            list.add(new CachedSettingEntry(SoundUtil.UI_VOLUME_SETTING, "UI Volume", 1, 0.05D, new String[0]));
        }
        try {
            List<Setting<?>> rawSettings = mod.getSettings();
            if (rawSettings != null) {
                for (int i = 0; i < rawSettings.size(); i++) {
                    Setting<?> s = rawSettings.get(i);
                    if (s == null) {
                        continue;
                    }
                    String sName = s.getName();
                    if (sName != null && (sName.startsWith("_") || sName.equalsIgnoreCase("UI Volume"))) {
                        continue;
                    }
                    if (isBindRelatedSetting(s, sName)) {
                        continue;
                    }

                    int type = -1;
                    double step = 0.1D;
                    String[] opts = null;

                    if (s instanceof BooleanSetting) {
                        type = 0;
                    } else if (s instanceof NumberSetting ns) {
                        type = 1;
                        step = extractNumberSettingStep(ns);
                    } else if (s instanceof ModeSetting ms) {
                        type = 2;
                        List<String> modes = ms.getModes();
                        opts = modes != null ? modes.toArray(new String[0]) : new String[0];
                    } else if (s instanceof MultiModeSetting mms) {
                        type = 3;
                        opts = extractMultiModeOptions(mms);
                    } else if (s instanceof StringSetting) {
                        type = 4;
                    } else if (s instanceof RangeSetting rs) {
                        type = 5;
                        step = rs.getStep();
                    }
                    if (type != -1) {
                        list.add(new CachedSettingEntry(s, sName, type, step, opts));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return list.toArray(new CachedSettingEntry[0]);
    }

    private static String resolvePremiumDescription(String moduleName, String fallback) {
        if (moduleName != null) {
            String key = moduleName.trim().toLowerCase(Locale.ROOT).replace(" ", "");
            switch (key) {
                case "silentaura", "killaura" -> { return "Automatically attacks nearby targets with silent rotations"; }
                case "autocrystal" -> { return "Places and detonates End Crystals with damage prediction"; }
                case "autototem" -> { return "Automatically equips Totems of Undying to your offhand"; }
                case "lungehelper", "autolunge" -> { return "Executes timed weapon swaps for instant lunge momentum"; }
                case "automace", "macetarget" -> { return "Switches to Mace mid-fall for high-damage smash hits"; }
                case "autoelytra", "elytratarget" -> { return "Deploys and manages Elytra flight automatically in midair"; }
                case "elytrahelper" -> { return "Swaps between Chestplate and Elytra on keybind"; }
                case "aimassist" -> { return "Smoothly guides crosshair toward targets using legit curves"; }
                case "esp" -> { return "Highlights players and entities through walls"; }
                case "nametags" -> { return "Renders clear health, armor, and distance tags above players"; }
                case "nohurtcam" -> { return "Removes camera shake when taking damage"; }
                case "nameprotect" -> { return "Masks your username and friends across chat and HUD"; }
                case "arraylist" -> { return "Displays active modules in an animated screen-edge list"; }
                case "notifications" -> { return "Shows sleek toast alerts for toggles and combat events"; }
                case "targethud" -> { return "Displays target health, armor durability, and totem pops"; }
                case "keybinds" -> { return "Lists bound modules and their live toggle states"; }
                case "ambience" -> { return "Customizes sky, fog, time, and weather atmosphere"; }
            }
        }
        if (fallback != null && !fallback.trim().isEmpty()) {
            String clean = fallback.trim();
            if (clean.endsWith(".")) {
                clean = clean.substring(0, clean.length() - 1);
            }
            return clean.length() > 64 ? clean.substring(0, 61) + "..." : clean;
        }
        return "Configure " + (moduleName != null ? moduleName : "module") + " settings";
    }

    private int mapCategoryToPillIndex(ModuleCategory cat) {
        if (cat == null) {
            return 1;
        }
        String name = cat.name().toUpperCase(Locale.ROOT);
        if (name.contains("COMBAT")) {
            return 1;
        }
        if (name.contains("MOVE")) {
            return 2;
        }
        if (name.contains("VISUAL") || name.contains("RENDER")) {
            return 3;
        }
        if (name.contains("PLAYER")) {
            return 4;
        }
        return 5;
    }

    private void ensureGlfwCallbacksHooked() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return;
        }
        long windowHandle = mc.getWindow().handle();
        if (windowHandle == 0L || hookedWindowHandle == windowHandle) {
            return;
        }
        hookedWindowHandle = windowHandle;

        prevKeyCallback = GLFW.glfwSetKeyCallback(windowHandle, (window, key, scancode, action, mods) -> {
            Minecraft client = Minecraft.getInstance();
            if (client != null) {
                if (action == GLFW.GLFW_PRESS) {
                    boolean bindingAny = (client.screen instanceof GlassClickGuiScreen g)
                            && (g.listeningForGuiKeybind || g.listeningForPanicKeybind || g.listeningForFriendBind || g.bindingRow != null);
                    if (!bindingAny && CleanStateManager.onKeyPressed(key)) {
                        return;
                    }
                }
                if (client.screen instanceof GlassClickGuiScreen gui) {
                    if (gui.handleGlfwKeyCallback(key, scancode, action, mods)) {
                        return;
                    }
                } else if (client.screen == null && action == GLFW.GLFW_PRESS) {
                    if (getInstance().onGlobalKeyPressFromCallback(key)) {
                        return;
                    }
                }
            }
            if (prevKeyCallback != null) {
                prevKeyCallback.invoke(window, key, scancode, action, mods);
            }
        });

        prevCharCallback = GLFW.glfwSetCharCallback(windowHandle, (window, codepoint) -> {
            Minecraft client = Minecraft.getInstance();
            if (client != null && client.screen instanceof GlassClickGuiScreen gui) {
                if (gui.handleGlfwCharCallback(codepoint)) {
                    return;
                }
            }
            if (prevCharCallback != null) {
                prevCharCallback.invoke(window, codepoint);
            }
        });

        prevMouseButtonCallback = GLFW.glfwSetMouseButtonCallback(windowHandle, (window, button, action, mods) -> {
            Minecraft client = Minecraft.getInstance();
            if (client != null && client.screen instanceof GlassClickGuiScreen gui && action == GLFW.GLFW_PRESS) {
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    gui.pendingLeftClickFromCallback = true;
                } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    gui.pendingRightClickFromCallback = true;
                }
            }
            if (prevMouseButtonCallback != null) {
                prevMouseButtonCallback.invoke(window, button, action, mods);
            }
        });
    }

    private boolean handleGlfwKeyCallback(int key, int scancode, int action, int mods) {
        if (action != GLFW.GLFW_PRESS && action != GLFW.GLFW_REPEAT) {
            return false;
        }

        if (listeningForPanicKeybind) {
            if (action != GLFW.GLFW_PRESS) {
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
                CleanStateManager.setPanicKey(-1);
                SoundUtil.playTogglePop(false);
            } else if (key >= GLFW.GLFW_KEY_SPACE && key <= GLFW.GLFW_KEY_LAST) {
                CleanStateManager.setPanicKey(key);
                SoundUtil.playTogglePop(true);
            } else {
                return true;
            }
            bentoCachedPanicKey = Integer.MIN_VALUE;
            listeningForPanicKeybind = false;
            waitingForBindRelease = false;
            saveConfigNow();
            int pk = CleanStateManager.getPanicKey();
            HudManager.pushNotification("CleanState",
                    pk > 0 ? ("Panic Key: " + formatBoundKeyDisplayName(pk)) : "Panic Key cleared",
                    HudManager.TYPE_ENABLED);
            return true;
        }

        if (listeningForGuiKeybind) {
            if (action != GLFW.GLFW_PRESS) {
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
                ClientThemeManager.setClickGuiKey(GLFW.GLFW_KEY_RIGHT_SHIFT);
                SoundUtil.playTogglePop(false);
            } else if (key > 0 && key != GLFW.GLFW_KEY_UNKNOWN) {
                ClientThemeManager.setClickGuiKey(key);
                SoundUtil.playTogglePop(true);
            } else {
                return true;
            }
            bentoCachedGuiKey = Integer.MIN_VALUE;
            int boundNow = ClientThemeManager.getClickGuiKey();
            syncClickGuiKeyToBindings(boundNow);
            listeningForGuiKeybind = false;
            waitingForBindRelease = false;
            lastClickGuiToggleMs = System.currentTimeMillis();
            wasClickGuiKeyDownInGame = true;
            saveConfigNow();
            HudManager.pushNotification("ClickGUI", "Bind set to " + formatBoundKeyDisplayName(boundNow), HudManager.TYPE_ENABLED);
            return true;
        }

        if (!isSearchBarFocused()) {
            int guiKey = ClientThemeManager.getClickGuiKey();
            if ((guiKey > 0 && key == guiKey) || key == GLFW.GLFW_KEY_RIGHT_SHIFT) {
                return true;
            }
        }

        if (listeningForFriendBind) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
                FriendManager.setFriendBindKey(-1);
                SoundUtil.playTogglePop(false);
            } else if (key >= GLFW.GLFW_KEY_SPACE && key <= GLFW.GLFW_KEY_LAST) {
                FriendManager.setFriendBindKey(key);
                SoundUtil.playTogglePop(true);
            }
            listeningForFriendBind = false;
            waitingForBindRelease = false;
            return true;
        }

        if (bindingRow != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
                assignModuleBind(bindingRow, -1);
                SoundUtil.playTogglePop(false);
            } else if (key >= GLFW.GLFW_KEY_SPACE && key <= GLFW.GLFW_KEY_LAST) {
                assignModuleBind(bindingRow, key);
                SoundUtil.playTogglePop(true);
            }
            bindingRow = null;
            waitingForBindRelease = false;
            return true;
        }

        if (configInputFocused && activeTopTabIndex == 1) {
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (!configInputText.isEmpty()) {
                    configInputText = configInputText.substring(0, configInputText.length() - 1);
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_DELETE) {
                configInputText = "";
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                submitConfigSaveFromInput();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                configInputFocused = false;
                return true;
            }
            if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z && (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) {
                boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
                char ch = (char) ((shift ? 'A' : 'a') + (key - GLFW.GLFW_KEY_A));
                appendConfigInputCharFromKey(ch);
                return true;
            }
            if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9 && (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) {
                char ch = (char) ('0' + (key - GLFW.GLFW_KEY_0));
                appendConfigInputCharFromKey(ch);
                return true;
            }
            if (key == GLFW.GLFW_KEY_MINUS) {
                boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
                appendConfigInputCharFromKey(shift ? '_' : '-');
                return true;
            }
            return true;
        }

        if (activeStringSettingEntry != null && activeStringSettingEntry.setting instanceof StringSetting activeSs) {
            String curVal = activeSs.getValue() != null ? activeSs.getValue() : "";
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (!curVal.isEmpty()) {
                    activeSs.setValue(curVal.substring(0, curVal.length() - 1));
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_DELETE) {
                activeSs.setValue("");
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                activeStringSettingEntry = null;
                saveConfigNow();
                return true;
            }
            if (key == GLFW.GLFW_KEY_V && (mods & GLFW.GLFW_MOD_CONTROL) != 0) {
                Minecraft mc = Minecraft.getInstance();
                if (mc != null && mc.keyboardHandler != null) {
                    String clip = mc.keyboardHandler.getClipboard();
                    if (clip != null && !clip.isEmpty()) {
                        String cleaned = clip.replaceAll("[\r\n\t]", "");
                        String combined = curVal + cleaned;
                        if (combined.length() > activeSs.getMaxLength()) {
                            combined = combined.substring(0, activeSs.getMaxLength());
                        }
                        activeSs.setValue(combined);
                    }
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_SPACE) {
                if (curVal.length() < activeSs.getMaxLength()) {
                    lastKeyAppendedChar = ' ';
                    lastKeyAppendTimeNs = System.nanoTime();
                    activeSs.setValue(curVal + ' ');
                }
                return true;
            }
            if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z && (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) {
                boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
                char ch = (char) ((shift ? 'A' : 'a') + (key - GLFW.GLFW_KEY_A));
                if (curVal.length() < activeSs.getMaxLength()) {
                    lastKeyAppendedChar = ch;
                    lastKeyAppendTimeNs = System.nanoTime();
                    activeSs.setValue(curVal + ch);
                }
                return true;
            }
            if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9 && (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) {
                char ch = (char) ('0' + (key - GLFW.GLFW_KEY_0));
                if (curVal.length() < activeSs.getMaxLength()) {
                    lastKeyAppendedChar = ch;
                    lastKeyAppendTimeNs = System.nanoTime();
                    activeSs.setValue(curVal + ch);
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_MINUS) {
                boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
                char ch = shift ? '_' : '-';
                if (curVal.length() < activeSs.getMaxLength()) {
                    lastKeyAppendedChar = ch;
                    lastKeyAppendTimeNs = System.nanoTime();
                    activeSs.setValue(curVal + ch);
                }
                return true;
            }
            return true;
        }

        if (friendInputFocused && activeTopTabIndex == 3) {
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                if (!friendInputText.isEmpty()) {
                    friendInputText = friendInputText.substring(0, friendInputText.length() - 1);
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_DELETE) {
                friendInputText = "";
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                submitFriendInputNow();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                friendInputFocused = false;
                return true;
            }
            if (key == GLFW.GLFW_KEY_SPACE) {
                appendFriendInputCharFromKey(' ');
                return true;
            }
            if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z && (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) {
                boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
                char ch = (char) ((shift ? 'A' : 'a') + (key - GLFW.GLFW_KEY_A));
                appendFriendInputCharFromKey(ch);
                return true;
            }
            if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9 && (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) {
                char ch = (char) ('0' + (key - GLFW.GLFW_KEY_0));
                appendFriendInputCharFromKey(ch);
                return true;
            }
            if (key == GLFW.GLFW_KEY_MINUS) {
                boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
                appendFriendInputCharFromKey(shift ? '_' : '-');
                return true;
            }
            return true;
        }

        if (!searchFocused && action == GLFW.GLFW_PRESS && key == GLFW.GLFW_KEY_SLASH) {
            searchFocused = true;
            lastKeyAppendedChar = '/';
            lastKeyAppendTimeNs = System.nanoTime();
            SoundUtil.playClick();
            return true;
        }

        if (searchFocused) {
            if (key == GLFW.GLFW_KEY_BACKSPACE) {
                deleteLastSearchChar();
                return true;
            }
            if (key == GLFW.GLFW_KEY_DELETE) {
                if (!searchQuery.isEmpty()) {
                    searchQuery = "";
                    searchQueryLower = "";
                    targetScrollOffset = 0.0F;
                    filterDirty = true;
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                searchFocused = false;
                return true;
            }
            if (key == GLFW.GLFW_KEY_SPACE) {
                appendSearchCharFromKey(' ');
                return true;
            }
            if (key >= GLFW.GLFW_KEY_A && key <= GLFW.GLFW_KEY_Z && (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) {
                boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
                char ch = (char) ((shift ? 'A' : 'a') + (key - GLFW.GLFW_KEY_A));
                appendSearchCharFromKey(ch);
                return true;
            }
            if (key >= GLFW.GLFW_KEY_0 && key <= GLFW.GLFW_KEY_9 && (mods & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) {
                char ch = (char) ('0' + (key - GLFW.GLFW_KEY_0));
                appendSearchCharFromKey(ch);
                return true;
            }
            if (key == GLFW.GLFW_KEY_MINUS) {
                boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
                appendSearchCharFromKey(shift ? '_' : '-');
                return true;
            }
            return true;
        }

        if (key == GLFW.GLFW_KEY_DOWN) {
            targetScrollOffset = Mth.clamp(targetScrollOffset + 18.0F, 0.0F, maxScrollOffset);
            return true;
        }
        if (key == GLFW.GLFW_KEY_UP) {
            targetScrollOffset = Mth.clamp(targetScrollOffset - 18.0F, 0.0F, maxScrollOffset);
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_DOWN) {
            targetScrollOffset = Mth.clamp(targetScrollOffset + listHeight * 0.75F, 0.0F, maxScrollOffset);
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP) {
            targetScrollOffset = Mth.clamp(targetScrollOffset - listHeight * 0.75F, 0.0F, maxScrollOffset);
            return true;
        }

        return false;
    }


    private boolean handleGlfwCharCallback(int codepoint) {
        if (configInputFocused && activeTopTabIndex == 1) {
            if (codepoint < 32 || codepoint == 127) {
                return true;
            }
            char ch = (char) codepoint;
            long nowNs = System.nanoTime();
            if (Character.toLowerCase(ch) == Character.toLowerCase(lastKeyAppendedChar)
                    && (nowNs - lastKeyAppendTimeNs) < 25_000_000L) {
                lastKeyAppendedChar = 0;
                return true;
            }
            appendConfigInputCharRaw(ch);
            return true;
        }
        if (activeStringSettingEntry != null && activeStringSettingEntry.setting instanceof StringSetting charSs) {
            if (codepoint < 32 || codepoint == 127) {
                return true;
            }
            char ch = (char) codepoint;
            long nowNs = System.nanoTime();
            if (Character.toLowerCase(ch) == Character.toLowerCase(lastKeyAppendedChar)
                    && (nowNs - lastKeyAppendTimeNs) < 25_000_000L) {
                lastKeyAppendedChar = 0;
                return true;
            }
            String curVal = charSs.getValue() != null ? charSs.getValue() : "";
            if (curVal.length() < charSs.getMaxLength()) {
                charSs.setValue(curVal + ch);
            }
            return true;
        }
        if (friendInputFocused && activeTopTabIndex == 3) {
            if (codepoint < 32 || codepoint == 127) {
                return true;
            }
            char ch = (char) codepoint;
            long nowNs = System.nanoTime();
            if (Character.toLowerCase(ch) == Character.toLowerCase(lastKeyAppendedChar)
                    && (nowNs - lastKeyAppendTimeNs) < 25_000_000L) {
                lastKeyAppendedChar = 0;
                return true;
            }
            appendFriendInputCharRaw(ch);
            return true;
        }
        if (!searchFocused) {
            return false;
        }
        if (codepoint < 32 || codepoint == 127) {
            return true;
        }
        char ch = (char) codepoint;
        long nowNs = System.nanoTime();
        if (Character.toLowerCase(ch) == Character.toLowerCase(lastKeyAppendedChar)
                && (nowNs - lastKeyAppendTimeNs) < 25_000_000L) {
            lastKeyAppendedChar = 0;
            return true;
        }
        appendSearchCharRaw(ch);
        return true;
    }

    private void appendFriendInputCharFromKey(char ch) {
        lastKeyAppendedChar = ch;
        lastKeyAppendTimeNs = System.nanoTime();
        appendFriendInputCharRaw(ch);
    }

    private void appendFriendInputCharRaw(char ch) {
        if (friendInputText.length() >= 36) {
            return;
        }
        if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '-' || ch == ' ') {
            friendInputText += ch;
        }
    }

    private void appendSearchCharFromKey(char ch) {
        lastKeyAppendedChar = ch;
        lastKeyAppendTimeNs = System.nanoTime();
        appendSearchCharRaw(ch);
    }

    private void appendSearchCharRaw(char ch) {
        if (searchQuery.length() >= 28) {
            return;
        }
        searchQuery += ch;
        searchQueryLower = searchQuery.toLowerCase(Locale.ROOT);
        targetScrollOffset = 0.0F;
        filterDirty = true;
    }

    private void deleteLastSearchChar() {
        if (!searchQuery.isEmpty()) {
            searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
            searchQueryLower = searchQuery.toLowerCase(Locale.ROOT);
            targetScrollOffset = 0.0F;
            filterDirty = true;
        }
    }

    private void pollGlfwInputAndInteractions(int mouseX, int mouseY) {
        ensureGlfwCallbacksHooked();
        long windowHandle = GLFW.glfwGetCurrentContext();
        if (windowHandle == 0L) {
            return;
        }

        if (listeningForPanicKeybind) {
            if (waitingForBindRelease) {
                if (GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS
                        && GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_RIGHT) != GLFW.GLFW_PRESS) {
                    waitingForBindRelease = false;
                }
                return;
            }
            for (int k = GLFW.GLFW_KEY_SPACE; k <= GLFW.GLFW_KEY_LAST; k++) {
                if (GLFW.glfwGetKey(windowHandle, k) == GLFW.GLFW_PRESS) {
                    if (k == GLFW.GLFW_KEY_ESCAPE || k == GLFW.GLFW_KEY_BACKSPACE || k == GLFW.GLFW_KEY_DELETE) {
                        CleanStateManager.setPanicKey(-1);
                        SoundUtil.playTogglePop(false);
                    } else {
                        CleanStateManager.setPanicKey(k);
                        SoundUtil.playTogglePop(true);
                    }
                    bentoCachedPanicKey = Integer.MIN_VALUE;
                    listeningForPanicKeybind = false;
                    saveConfigNow();
                    int pk = CleanStateManager.getPanicKey();
                    HudManager.pushNotification("CleanState",
                            pk > 0 ? ("Panic Key: " + formatBoundKeyDisplayName(pk)) : "Panic Key cleared",
                            HudManager.TYPE_ENABLED);
                    return;
                }
            }
            return;
        }

        if (listeningForGuiKeybind) {
            if (waitingForBindRelease) {
                if (GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS
                        && GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_RIGHT) != GLFW.GLFW_PRESS) {
                    waitingForBindRelease = false;
                }
                return;
            }
            // Direct keyboard polling fallback (works even if GLFW key callback was overwritten)
            for (int k = GLFW.GLFW_KEY_SPACE; k <= GLFW.GLFW_KEY_LAST; k++) {
                if (GLFW.glfwGetKey(windowHandle, k) == GLFW.GLFW_PRESS) {
                    if (k == GLFW.GLFW_KEY_ESCAPE || k == GLFW.GLFW_KEY_BACKSPACE || k == GLFW.GLFW_KEY_DELETE) {
                        ClientThemeManager.setClickGuiKey(GLFW.GLFW_KEY_RIGHT_SHIFT);
                        SoundUtil.playTogglePop(false);
                    } else {
                        ClientThemeManager.setClickGuiKey(k);
                        SoundUtil.playTogglePop(true);
                    }
                    bentoCachedGuiKey = Integer.MIN_VALUE;
                    syncClickGuiKeyToBindings(ClientThemeManager.getClickGuiKey());
                    listeningForGuiKeybind = false;
                    lastClickGuiToggleMs = System.currentTimeMillis();
                    wasClickGuiKeyDownInGame = true;
                    saveConfigNow();
                    HudManager.pushNotification("ClickGUI", "Bind set to " + formatBoundKeyDisplayName(ClientThemeManager.getClickGuiKey()), HudManager.TYPE_ENABLED);
                    return;
                }
            }
            // Mouse buttons Middle..8
            for (int btn = GLFW.GLFW_MOUSE_BUTTON_MIDDLE; btn <= GLFW.GLFW_MOUSE_BUTTON_8; btn++) {
                if (GLFW.glfwGetMouseButton(windowHandle, btn) == GLFW.GLFW_PRESS) {
                    ClientThemeManager.setClickGuiKey(-100 - btn);
                    bentoCachedGuiKey = Integer.MIN_VALUE;
                    syncClickGuiKeyToBindings(ClientThemeManager.getClickGuiKey());
                    listeningForGuiKeybind = false;
                    lastClickGuiToggleMs = System.currentTimeMillis();
                    wasClickGuiKeyDownInGame = true;
                    saveConfigNow();
                    SoundUtil.playTogglePop(true);
                    return;
                }
            }
            return;
        }

        if (listeningForFriendBind) {
            if (waitingForBindRelease) {
                if (GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS
                        && GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_RIGHT) != GLFW.GLFW_PRESS) {
                    waitingForBindRelease = false;
                }
                return;
            }
            for (int btn = GLFW.GLFW_MOUSE_BUTTON_MIDDLE; btn <= GLFW.GLFW_MOUSE_BUTTON_8; btn++) {
                if (GLFW.glfwGetMouseButton(windowHandle, btn) == GLFW.GLFW_PRESS) {
                    FriendManager.setFriendBindKey(-100 - btn);
                    listeningForFriendBind = false;
                    SoundUtil.playTogglePop(true);
                    return;
                }
            }
            return;
        }

        if (bindingRow != null) {
            if (waitingForBindRelease) {
                if (GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS
                        && GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_RIGHT) != GLFW.GLFW_PRESS) {
                    waitingForBindRelease = false;
                }
                return;
            }
            // Direct keyboard polling fallback so module bind capture NEVER misses a keypress
            for (int k = GLFW.GLFW_KEY_SPACE; k <= GLFW.GLFW_KEY_LAST; k++) {
                if (GLFW.glfwGetKey(windowHandle, k) == GLFW.GLFW_PRESS) {
                    if (k == GLFW.GLFW_KEY_ESCAPE || k == GLFW.GLFW_KEY_BACKSPACE || k == GLFW.GLFW_KEY_DELETE) {
                        assignModuleBind(bindingRow, -1);
                        SoundUtil.playTogglePop(false);
                    } else {
                        assignModuleBind(bindingRow, k);
                        SoundUtil.playTogglePop(true);
                    }
                    bindingRow = null;
                    return;
                }
            }
            for (int btn = GLFW.GLFW_MOUSE_BUTTON_MIDDLE; btn <= GLFW.GLFW_MOUSE_BUTTON_8; btn++) {
                if (GLFW.glfwGetMouseButton(windowHandle, btn) == GLFW.GLFW_PRESS) {
                    assignModuleBind(bindingRow, -100 - btn);
                    bindingRow = null;
                    SoundUtil.playTogglePop(true);
                    return;
                }
            }
            return;
        }

        boolean leftDown = GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean rightDown = GLFW.glfwGetMouseButton(windowHandle, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        boolean cbLeft = pendingLeftClickFromCallback;
        boolean cbRight = pendingRightClickFromCallback;
        pendingLeftClickFromCallback = false;
        pendingRightClickFromCallback = false;
        boolean leftClicked = !wasLeftMouseDown && (leftDown || cbLeft);
        boolean rightClicked = !wasRightMouseDown && (rightDown || cbRight);
        // Synchronize pressed state immediately when callback fired so next polled frame never double-triggers
        wasLeftMouseDown = leftDown || cbLeft;
        wasRightMouseDown = rightDown || cbRight;

        if (leftClicked || rightClicked) {
            long nowClickMs = System.currentTimeMillis();
            if (nowClickMs - lastClickTime < 150L) {
                leftClicked = false;
                rightClicked = false;
            } else {
                lastClickTime = nowClickMs;
            }
        }

        if (HudManager.isLayoutEditorActive()) {
            if (leftClicked) {
                if (HudManager.handleLayoutEditorClick(this.width, this.height, mouseX, mouseY)) {
                    SoundUtil.playClick();
                    saveConfigNow();
                }
            } else if (leftDown) {
                HudManager.handleLayoutEditorDrag(this.width, this.height, mouseX, mouseY);
            } else {
                if (HudManager.handleLayoutEditorRelease()) {
                    saveConfigNow();
                }
            }
            return;
        }

        if (leftDown) {
            if (activeDraggingSliderEntry != null && activeSliderTrackW > 0) {
                NumberSetting ns = (NumberSetting) activeDraggingSliderEntry.setting;
                double ratio = Mth.clamp((double) (mouseX - activeSliderTrackX) / (double) activeSliderTrackW, 0.0D, 1.0D);
                double rawVal = ns.getMin() + ratio * (ns.getMax() - ns.getMin());
                double inc = activeDraggingSliderEntry.step;
                if (inc > 0.0D) {
                    rawVal = Math.round(rawVal / inc) * inc;
                }
                ns.setValue(Mth.clamp(rawVal, ns.getMin(), ns.getMax()));
                updateCachedSliderStringIfNeeded(activeDraggingSliderEntry);
                return;
            }
            if (activeDraggingRangeEntry != null && activeRangeTrackW > 0) {
                RangeSetting rs = (RangeSetting) activeDraggingRangeEntry.setting;
                double ratio = Mth.clamp((double) (mouseX - activeRangeTrackX) / (double) activeRangeTrackW, 0.0D, 1.0D);
                double rawVal = rs.getMinLimit() + ratio * (rs.getMaxLimit() - rs.getMinLimit());
                if (activeDraggingRangeThumb == 0) {
                    rs.setLowValue(rawVal);
                } else {
                    rs.setHighValue(rawVal);
                }
                updateCachedRangeStringIfNeeded(activeDraggingRangeEntry);
                return;
            }
            if (draggingPanelOpacitySlider && clientOpacitySliderW > 0) {
                float r = Mth.clamp((float) (mouseX - clientOpacitySliderX) / (float) clientOpacitySliderW, 0.0F, 1.0F);
                ClientThemeManager.setPanelOpacity(0.55F + r * 0.40F);
                return;
            }
            if (draggingFloatingSizeSlider && clientFloatSizeSliderW > 0) {
                float r = Mth.clamp((float) (mouseX - clientFloatSizeSliderX) / (float) clientFloatSizeSliderW, 0.0F, 1.0F);
                ClientThemeManager.setFloatingButtonSize(20.0F + r * 16.0F);
                return;
            }
            if (draggingScrollbar && maxScrollOffset > 0.0F) {
                float deltaY = mouseY - scrollbarDragStartMouseY;
                float scrollScale = maxScrollOffset / (float) Math.max(1, listHeight - 30);
                targetScrollOffset = Mth.clamp(scrollbarDragStartOffset + deltaY * scrollScale, 0.0F, maxScrollOffset);
                scrollOffset = targetScrollOffset;
                return;
            }
        } else {
            if (activeDraggingSliderEntry != null || activeDraggingRangeEntry != null) {
                saveConfigNow();
            }
            activeDraggingSliderEntry = null;
            activeDraggingRangeEntry = null;
            activeDraggingRangeThumb = -1;
            hudDraggingWidgetIndex = -1;
            hudDraggingSliderType = -1;
            if (draggingPanelOpacitySlider || draggingFloatingSizeSlider) {
                saveConfigNow();
            }
            draggingPanelOpacitySlider = false;
            draggingFloatingSizeSlider = false;
            draggingScrollbar = false;
        }

        if (!leftClicked && !rightClicked) {
            return;
        }

        if (activeStringSettingEntry != null) {
            activeStringSettingEntry = null;
            saveConfigNow();
        }

        if (leftClicked) {
            for (int i = 0; i < TOP_TABS.length; i++) {
                if (isHovered(mouseX, mouseY, topTabX[i], navContainerY, topTabW[i], navContainerH)) {
                    if (activeStringSettingEntry != null) {
                        activeStringSettingEntry = null;
                        saveConfigNow();
                    }
                    if (activeTopTabIndex != i) {
                        activeTopTabIndex = i;
                        SoundUtil.playClick();
                    }
                    return;
                }
            }

            if (activeTopTabIndex == 0 && isHovered(mouseX, mouseY, searchBoxX, searchBoxY, searchBoxW, searchBoxH)) {
                if (searchFocused || !searchQuery.isEmpty()) {
                    if (isHovered(mouseX, mouseY, searchClearBtnX, searchBtnY, 14, 14)) {
                        if (!searchQuery.isEmpty()) {
                            searchQuery = "";
                            searchQueryLower = "";
                            targetScrollOffset = 0.0F;
                            filterDirty = true;
                        }
                        searchFocused = true;
                        SoundUtil.playClick();
                        return;
                    }
                    if (isHovered(mouseX, mouseY, searchBackspaceBtnX, searchBtnY, 16, 14)) {
                        deleteLastSearchChar();
                        searchFocused = true;
                        SoundUtil.playClick();
                        return;
                    }
                }
                if (!searchFocused) {
                    searchFocused = true;
                    SoundUtil.playClick();
                }
                return;
            } else {
                searchFocused = false;
            }

            if (activeTopTabIndex == 0) for (int i = 0; i < CATEGORY_PILLS.length; i++) {
                int px = categoryPillX[i];
                int pw = categoryPillW[i];
                if (px + pw <= listRight && isHovered(mouseX, mouseY, px, searchBoxY, pw, searchBoxH)) {
                    if (activeCategoryIndex != i) {
                        activeCategoryIndex = i;
                        targetScrollOffset = 0.0F;
                        scrollOffset = 0.0F;
                        filterDirty = true;
                        SoundUtil.playClick();
                    }
                    return;
                }
            }

            if (activeTopTabIndex == 0 && maxScrollOffset > 1.0F && isHovered(mouseX, mouseY, listRight - 6, listTop, 8, listHeight)) {
                draggingScrollbar = true;
                scrollbarDragStartMouseY = mouseY;
                scrollbarDragStartOffset = scrollOffset;
                return;
            }
        }

        if (leftClicked && guardRetryTabKey != null
                && isHovered(mouseX, mouseY, guardRetryBtnX, guardRetryBtnY, guardRetryBtnW, guardRetryBtnH)) {
            RenderSafeGuard.resetPanel(guardRetryTabKey);
            guardRetryTabKey = null;
            SoundUtil.playClick();
            return;
        }
                if (activeTopTabIndex == 1) {
            handleConfigsTabClick(mouseX, mouseY, leftClicked, rightClicked);
            return;
        }
        if (activeTopTabIndex == 2) {
            handleHudTabClick(mouseX, mouseY, leftClicked, rightClicked);
            return;
        }
        if (activeTopTabIndex == 3) {
            handleFriendsTabClick(mouseX, mouseY, leftClicked, rightClicked);
            return;
        }
        if (activeTopTabIndex == 5) {
            handleUpdaterTabClick(mouseX, mouseY, leftClicked, rightClicked);
            return;
        }
        if (activeTopTabIndex == 0 && isHovered(mouseX, mouseY, listLeft, listTop, listRight - listLeft, listHeight)) {
            handleModuleListClick(mouseX, mouseY, leftClicked, rightClicked);
        } else if (activeTopTabIndex == 4) {
            int bentoTop = navContainerY + navContainerH + 10;
            int ctRes = ClientTabRenderer.handleClick(mouseX, mouseY, leftClicked, rightClicked);
            if (ctRes == 1) {
                listeningForGuiKeybind = true;
                listeningForPanicKeybind = false;
                waitingForBindRelease = true;
            } else if (ctRes == 2) {
                listeningForPanicKeybind = true;
                listeningForGuiKeybind = false;
                waitingForBindRelease = true;
            } else if (ctRes == 3) {
                saveConfigNow();
            }
        }
    }

    private void handleFriendsTabClick(int mouseX, int mouseY, boolean leftClicked, boolean rightClicked) {
        if (!leftClicked && !rightClicked) {
            return;
        }
        if (isHovered(mouseX, mouseY, friendInputBoxX, friendInputBoxY, friendInputBoxW, friendInputBoxH)) {
            friendInputFocused = true;
            searchFocused = false;
            SoundUtil.playClick();
            return;
        } else {
            friendInputFocused = false;
        }

        if (leftClicked && isHovered(mouseX, mouseY, friendAddBtnX, friendAddBtnY, friendAddBtnW, friendAddBtnH)) {
            submitFriendInputNow();
            return;
        }

        if (isHovered(mouseX, mouseY, friendBindBtnX, friendBindBtnY, friendBindBtnW, friendBindBtnH)) {
            if (rightClicked) {
                FriendManager.setFriendBindKey(-1);
                listeningForFriendBind = false;
                SoundUtil.playTogglePop(false);
            } else {
                listeningForFriendBind = true;
                waitingForBindRelease = true;
                SoundUtil.playClick();
            }
            return;
        }

        if (leftClicked && isHovered(mouseX, mouseY, listLeft, listTop, listRight - listLeft, listHeight)) {
            List<FriendRecord> friends = FriendManager.getSortedFriends();
            int friendRowH = 40;
            int scrollInt = Math.round(friendScrollOffset);
            for (int i = 0; i < friends.size(); i++) {
                FriendRecord rec = friends.get(i);
                int rowTop = listTop + i * friendRowH - scrollInt;
                int rowBottom = rowTop + friendRowH;
                if (rowBottom < listTop || rowTop > listBottom) {
                    continue;
                }
                int remW = 28;
                int remH = 18;
                int remX = listLeft + rowWidth - remW - 10;
                int remY = rowTop + (friendRowH - remH) / 2;
                if (isHovered(mouseX, mouseY, remX, remY, remW, remH)) {
                    FriendManager.removeFriend(rec.uuid);
                    saveConfigNow();
                    SoundUtil.playTogglePop(false);
                    return;
                }
            }
        }
    }

    private void handleModuleListClick(int mouseX, int mouseY, boolean leftClicked, boolean rightClicked) {
        int scrollInt = Math.round(scrollOffset);
        int toggleW = TOGGLE_PILL_WIDTH;

        for (int i = 0; i < filteredRowCount; i++) {
            CachedModuleRow row = filteredRows[i];
            int cardX = row.cachedColW > 0 ? row.cachedColX : listLeft;
            int cardW = row.cachedColW > 0 ? row.cachedColW : rowWidth;
            boolean compactCard = cardW < 340;
            int rowTop = listTop + row.cachedYOffset - scrollInt;
            int rowBottom = rowTop + row.cachedTotalHeight;
            if (rowBottom < listTop || rowTop > listBottom) {
                continue;
            }

            if (isHovered(mouseX, mouseY, cardX, rowTop, cardW, ROW_HEIGHT)) {
                boolean isActionMacro = isActionMacroRow(row);
                int toggleX = cardX + cardW - toggleW - (compactCard ? 8 : 12);
                int rowChevronX = isActionMacro ? (cardX + cardW - 16) : (toggleX - (compactCard ? 11 : 14));
                int bindPillW = row.cachedBindPillWidth;
                int bindPillH = 15;
                int bindPillX = rowChevronX - bindPillW - (compactCard ? 5 : 8);
                int bindPillY = rowTop + (ROW_HEIGHT - bindPillH) / 2;
                int starPillX = bindPillX - 21;

                if (leftClicked && isHovered(mouseX, mouseY, starPillX, bindPillY, 15, bindPillH)) {
                    boolean nowFav = attrium.ru.manager.ModuleFavoritesManager.toggleFavorite(row.name);
                    SoundUtil.playTogglePop(nowFav);
                    filterDirty = true;
                    return;
                }

                if ((leftClicked || rightClicked) && isHovered(mouseX, mouseY, bindPillX, bindPillY, bindPillW, bindPillH)) {
                    bindingRow = row;
                    waitingForBindRelease = true;
                    SoundUtil.playClick();
                    return;
                }

                if (isActionMacro) {
                    if ((leftClicked || rightClicked) && row.settings.length > 0) {
                        row.expanded = !row.expanded;
                        layoutDirty = true;
                        SoundUtil.playCollapse(row.expanded);
                    }
                    return;
                }

                if (leftClicked && row.settings.length > 0 && isHovered(mouseX, mouseY, rowChevronX - 4, rowTop + 8, 16, ROW_HEIGHT - 16)) {
                    row.expanded = !row.expanded;
                    layoutDirty = true;
                    SoundUtil.playCollapse(row.expanded);
                    return;
                }

                if (leftClicked) {
                    row.module.toggle();
                    saveConfigNow();
                    SoundUtil.playTogglePop(row.module.isEnabled());
                    return;
                }

                if (rightClicked) {
                    if (row.settings.length > 0) {
                        row.expanded = !row.expanded;
                        layoutDirty = true;
                        SoundUtil.playCollapse(row.expanded);
                    }
                    return;
                }
            }

            if (row.expanded
                    && isHovered(mouseX, mouseY, cardX, rowTop + ROW_HEIGHT, cardW, row.cachedTotalHeight - ROW_HEIGHT)) {
                int drawerX = cardX + 4;
                int drawerW = cardW - 8;
                int curY = rowTop + ROW_HEIGHT + 5;

                for (int s = 0; s < row.settings.length; s++) {
                    CachedSettingEntry se = row.settings[s];
                    if (!se.visible) {
                        continue;
                    }
                    int rowH = computeSettingRowHeight(se, drawerW);
                    if (isHovered(mouseX, mouseY, drawerX, curY, drawerW, rowH)) {
                        handleSettingRowClick(se, drawerX, curY, drawerW, mouseX, mouseY, leftClicked);
                        layoutDirty = true;
                        return;
                    }
                    curY += rowH;
                }
            }
        }
    }

    private void handleSettingRowClick(
            CachedSettingEntry se,
            int drawerX,
            int curY,
            int drawerW,
            int mouseX,
            int mouseY,
            boolean leftClicked
    ) {
        int rowH = computeSettingRowHeight(se, drawerW);
        boolean stacked = rowH > SETTING_ROW_HEIGHT;
        int labelX = drawerX + 14;
        int gap = 3;

        switch (se.type) {
            case 0 -> {
                if (leftClicked) {
                    BooleanSetting bs = (BooleanSetting) se.setting;
                    Object raw = ((Setting<?>) bs).getValue();
                    boolean curState = (raw instanceof Boolean b) ? b : (raw instanceof Number n && n.intValue() > 0);
                    boolean nextState = !curState;
                    bs.setValue(nextState);
                    saveConfigNow();
                    SoundUtil.playTogglePop(nextState);
                }
            }
            case 1 -> {
                if (leftClicked) {
                    NumberSetting ns = (NumberSetting) se.setting;
                    int trackW = stacked ? Math.max(60, drawerW - 28) : Mth.clamp(drawerW - se.cachedNameWidth - 68, 64, 120);
                    int trackX = stacked ? labelX : (drawerX + drawerW - trackW - 14);
                    activeDraggingSliderEntry = se;
                    activeSliderTrackX = trackX;
                    activeSliderTrackW = trackW;
                    double ratio = Mth.clamp((double) (mouseX - trackX) / (double) trackW, 0.0D, 1.0D);
                    double rawVal = ns.getMin() + ratio * (ns.getMax() - ns.getMin());
                    double inc = se.step;
                    if (inc > 0.0D) {
                        rawVal = Math.round(rawVal / inc) * inc;
                    }
                    ns.setValue(Mth.clamp(rawVal, ns.getMin(), ns.getMax()));
                    updateCachedSliderStringIfNeeded(se);
                    SoundUtil.playClick();
                }
            }
            case 2 -> {
                ModeSetting ms = (ModeSetting) se.setting;
                if (!stacked) {
                    int rightEdge = drawerX + drawerW - 14;
                    for (int m = se.modeOptions.length - 1; m >= 0; m--) {
                        String modeLabel = se.modeOptions[m];
                        int pw = se.modePillWidths[m];
                        int px = rightEdge - pw;
                        int py = curY + 4;
                        if (isHovered(mouseX, mouseY, px, py, pw, 18)) {
                            ms.setValue(modeLabel);
                            saveConfigNow();
                            SoundUtil.playClick();
                            return;
                        }
                        rightEdge = px - gap;
                    }
                } else {
                    int wrapAvail = Math.max(64, drawerW - 28);
                    int maxRight = labelX + wrapAvail;
                    int px = labelX;
                    int py = curY + 19;
                    for (int m = 0; m < se.modeOptions.length; m++) {
                        String modeLabel = se.modeOptions[m];
                        int pw = Math.min(wrapAvail, Math.max(24, se.modePillWidths[m]));
                        if (px > labelX && px + pw > maxRight) {
                            px = labelX;
                            py += 20;
                        }
                        if (isHovered(mouseX, mouseY, px, py, pw, 17)) {
                            ms.setValue(modeLabel);
                            saveConfigNow();
                            SoundUtil.playClick();
                            return;
                        }
                        px += pw + gap;
                    }
                }
                if (leftClicked && se.modeOptions.length > 0) {
                    List<String> modes = ms.getModes();
                    int idx = modes.indexOf(ms.getValue());
                    ms.setValue(modes.get((idx + 1) % modes.size()));
                    saveConfigNow();
                    SoundUtil.playClick();
                }
            }
            case 3 -> {
                MultiModeSetting mms = (MultiModeSetting) se.setting;
                if (!stacked) {
                    int rightEdge = drawerX + drawerW - 14;
                    for (int m = se.modeOptions.length - 1; m >= 0; m--) {
                        String opt = se.modeOptions[m];
                        int pw = se.modePillWidths[m];
                        int px = rightEdge - pw;
                        int py = curY + 4;
                        if (isHovered(mouseX, mouseY, px, py, pw, 18)) {
                            toggleMultiModeOption(mms, opt);
                            saveConfigNow();
                            SoundUtil.playTogglePop(mms.isSelected(opt));
                            return;
                        }
                        rightEdge = px - gap;
                    }
                } else {
                    int wrapAvail = Math.max(64, drawerW - 28);
                    int maxRight = labelX + wrapAvail;
                    int px = labelX;
                    int py = curY + 19;
                    for (int m = 0; m < se.modeOptions.length; m++) {
                        String opt = se.modeOptions[m];
                        int pw = Math.min(wrapAvail, Math.max(24, se.modePillWidths[m]));
                        if (px > labelX && px + pw > maxRight) {
                            px = labelX;
                            py += 20;
                        }
                        if (isHovered(mouseX, mouseY, px, py, pw, 17)) {
                            toggleMultiModeOption(mms, opt);
                            saveConfigNow();
                            SoundUtil.playTogglePop(mms.isSelected(opt));
                            return;
                        }
                        px += pw + gap;
                    }
                }
            }
            case 4 -> {
                if (leftClicked) {
                    activeStringSettingEntry = se;
                    searchFocused = false;
                    friendInputFocused = false;
                    SoundUtil.playClick();
                }
            }
            case 5 -> {
                if (leftClicked) {
                    RangeSetting rs = (RangeSetting) se.setting;
                    int trackW = Math.max(80, drawerW - 28);
                    int trackX = labelX;
                    double minLim = rs.getMinLimit();
                    double maxLim = rs.getMaxLimit();
                    double span = Math.max(1.0E-6D, maxLim - minLim);
                    double lowPx = trackX + trackW * Mth.clamp((rs.getLowValue() - minLim) / span, 0.0D, 1.0D);
                    double highPx = trackX + trackW * Mth.clamp((rs.getHighValue() - minLim) / span, 0.0D, 1.0D);
                    double midPx = (lowPx + highPx) * 0.5D;
                    int chosenThumb = (mouseX <= midPx) ? 0 : 1;

                    activeDraggingRangeEntry = se;
                    activeDraggingRangeThumb = chosenThumb;
                    activeRangeTrackX = trackX;
                    activeRangeTrackW = trackW;

                    double ratio = Mth.clamp((double) (mouseX - trackX) / (double) trackW, 0.0D, 1.0D);
                    double rawVal = minLim + ratio * span;
                    if (chosenThumb == 0) {
                        rs.setLowValue(rawVal);
                    } else {
                        rs.setHighValue(rawVal);
                    }
                    updateCachedRangeStringIfNeeded(se);
                    SoundUtil.playClick();
                }
            }
        }
        saveConfigNow(); /* attrium-autosave-on-edit */
    }

    private void refreshModuleBindLabelIfNeeded(CachedModuleRow row, boolean forceRecalcWidth) {
        int key = resolveEffectiveBindKey(row);
        if (!forceRecalcWidth && key == row.lastObservedKey) {
            return;
        }
        row.lastObservedKey = key;
        row.cachedBindText = formatBoundKeyDisplayName(key);
        row.cachedBindComponent = Component.literal(row.cachedBindText).withStyle(nunitoRegularStyle);
        if (this.font != null) {
            row.cachedBindTextWidth = this.font.width(row.cachedBindComponent);
            row.cachedBindPillWidth = Math.max(30, row.cachedBindTextWidth + 12);
        }
    }

    private static String formatBoundKeyDisplayName(int key) {
        if (key == GLFW.GLFW_KEY_UNKNOWN || key == 0 || key == -1) {
            return "NONE";
        }
        if (key < -1) {
            int btn = -100 - key;
            return "M" + (btn + 1);
        }
        switch (key) {
            case GLFW.GLFW_KEY_LEFT_SHIFT -> {
                return "LSHIFT";
            }
            case GLFW.GLFW_KEY_RIGHT_SHIFT -> {
                return "RSHIFT";
            }
            case GLFW.GLFW_KEY_LEFT_CONTROL -> {
                return "LCTRL";
            }
            case GLFW.GLFW_KEY_RIGHT_CONTROL -> {
                return "RCTRL";
            }
            case GLFW.GLFW_KEY_LEFT_ALT -> {
                return "LALT";
            }
            case GLFW.GLFW_KEY_RIGHT_ALT -> {
                return "RALT";
            }
            case GLFW.GLFW_KEY_SPACE -> {
                return "SPACE";
            }
            case GLFW.GLFW_KEY_TAB -> {
                return "TAB";
            }
            case GLFW.GLFW_KEY_CAPS_LOCK -> {
                return "CAPS";
            }
            default -> {
            }
        }
        try {
            String localized = InputConstants.Type.KEYSYM.getOrCreate(key).getDisplayName().getString();
            if (localized != null && !localized.isBlank() && !localized.startsWith("key.keyboard.")) {
                return localized.trim().toUpperCase(Locale.ROOT);
            }
        } catch (Throwable ignored) {
        }
        try {
            String glfwName = GLFW.glfwGetKeyName(key, 0);
            if (glfwName != null && !glfwName.isBlank()) {
                return glfwName.trim().toUpperCase(Locale.ROOT);
            }
        } catch (Throwable ignored) {
        }
        return "KEY " + key;
    }

    private static String formatSliderValue(double value, double increment) {
        if (increment >= 1.0D) {
            return Integer.toString((int) Math.round(value));
        }
        if (increment >= 0.1D) {
            return String.format(Locale.ROOT, "%.1f", value);
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static boolean isHovered(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX <= (x + w) && mouseY >= y && mouseY <= (y + h);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return !listeningForGuiKeybind && !listeningForPanicKeybind && !listeningForFriendBind && bindingRow == null;
    }

    private static int computeSliderTrackWidth(int drawerW, int labelWidth) {
        return Mth.clamp(drawerW - labelWidth - 68, 56, 120);
    }

    @Override
    public void onClose() {
        activeStringSettingEntry = null;
        searchFocused = false;
        friendInputFocused = false;
        configInputFocused = false;
        HudManager.setLayoutEditorActive(false, null);
        saveConfigNow();
        super.onClose();
    }

    private static final String[] CONFIG_SLOT_FILES = new String[]{
            "acc.json", // Slot 1: default
            "aav.json", // Slot 2: new config 2
            "aab.json", // Slot 3: new config 3
            "aan.json"  // Slot 4: new config 4
    };

    private static Path getConfigDirPath() {
        Path p = ClientThemeManager.getUnifiedConfigPath().getParent();
        return p != null ? p : Path.of("config");
    }

    private static Path getConfigFilePath() {
        return ClientThemeManager.getUnifiedConfigPath();
    }

    private static Path resolveSlotFilePath(String name) {
        String safe = sanitizeConfigName(name);
        if (safe.isEmpty() || "default".equalsIgnoreCase(safe) || "acc".equalsIgnoreCase(safe)) {
            return getConfigDirPath().resolve(CONFIG_SLOT_FILES[0]);
        }
        if ("aav".equalsIgnoreCase(safe) || "2".equals(safe) || "config2".equalsIgnoreCase(safe)) {
            return getConfigDirPath().resolve(CONFIG_SLOT_FILES[1]);
        }
        if ("aab".equalsIgnoreCase(safe) || "3".equals(safe) || "config3".equalsIgnoreCase(safe)) {
            return getConfigDirPath().resolve(CONFIG_SLOT_FILES[2]);
        }
        if ("aan".equalsIgnoreCase(safe) || "4".equals(safe) || "config4".equalsIgnoreCase(safe)) {
            return getConfigDirPath().resolve(CONFIG_SLOT_FILES[3]);
        }
        // Check if any existing slot 2..4 already has matching profileName
        for (int i = 1; i < CONFIG_SLOT_FILES.length; i++) {
            Path candidate = getConfigDirPath().resolve(CONFIG_SLOT_FILES[i]);
            JsonObject obj = readJsonFileOrEmpty(candidate);
            if (obj.has("profileName") && obj.get("profileName").isJsonPrimitive()
                    && safe.equalsIgnoreCase(obj.get("profileName").getAsString())) {
                return candidate;
            }
        }
        // Otherwise pick the first unused slot among aav.json (2), aab.json (3), aan.json (4)
        for (int i = 1; i < CONFIG_SLOT_FILES.length; i++) {
            Path candidate = getConfigDirPath().resolve(CONFIG_SLOT_FILES[i]);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        // All 4 slots occupied: overwrite slot 2 (aav.json)
        return getConfigDirPath().resolve(CONFIG_SLOT_FILES[1]);
    }

    private static JsonObject readJsonFileOrEmpty(Path path) {
        try {
            if (path != null && Files.exists(path)) {
                String raw = Files.readString(path, StandardCharsets.UTF_8);
                if (raw != null && !raw.isBlank()) {
                    JsonElement el = JsonParser.parseString(raw);
                    if (el != null && el.isJsonObject()) {
                        return el.getAsJsonObject();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return new JsonObject();
    }

    private static void writeJsonFile(Path path, JsonObject root) throws java.io.IOException {
        synchronized (CONFIG_IO_LOCK) {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = path.resolveSibling(path.getFileName().toString() + ".tmp");
            try {
                Files.writeString(tmp, CONFIG_GSON.toJson(root), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (java.io.IOException atomicErr) {
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (java.io.IOException ex) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (java.io.IOException ignored) {
                }
                throw ex;
            }
        }
    }

    private static JsonObject readUnifiedRootOrEmpty() {
        return readJsonFileOrEmpty(getConfigFilePath());
    }

    private static void writeUnifiedRoot(JsonObject root) throws java.io.IOException {
        writeJsonFile(getConfigFilePath(), root);
    }

    private static String sanitizeConfigName(String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.trim().replaceAll("[^a-zA-Z0-9_-]", "");
        if (cleaned.length() > 28) {
            cleaned = cleaned.substring(0, 28);
        }
        return cleaned;
    }

    private void setConfigStatus(String message) {
        this.configStatusMessage = message != null ? message : "";
        this.configStatusExpireMs = System.currentTimeMillis() + 3000L;
    }

    private void appendConfigInputCharFromKey(char ch) {
        lastKeyAppendedChar = ch;
        lastKeyAppendTimeNs = System.nanoTime();
        appendConfigInputCharRaw(ch);
    }

    private void appendConfigInputCharRaw(char ch) {
        if (configInputText.length() >= 28) {
            return;
        }
        if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '-') {
            configInputText += ch;
        }
    }

    private void refreshSavedConfigList(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && (now - lastConfigListRefreshMs) < 1000L && !cachedConfigNames.isEmpty()) {
            return;
        }
        lastConfigListRefreshMs = now;
        cachedConfigNames.clear();
        cachedConfigNames.add("default");
        try {
            Path dir = getConfigDirPath();
            for (int i = 1; i < CONFIG_SLOT_FILES.length; i++) {
                Path p = dir.resolve(CONFIG_SLOT_FILES[i]);
                if (Files.exists(p)) {
                    JsonObject obj = readJsonFileOrEmpty(p);
                    String disp = (obj.has("profileName") && obj.get("profileName").isJsonPrimitive())
                            ? sanitizeConfigName(obj.get("profileName").getAsString())
                            : "";
                    if (disp.isEmpty()) {
                        disp = CONFIG_SLOT_FILES[i].replace(".json", "");
                    }
                    if (!cachedConfigNames.contains(disp)) {
                        cachedConfigNames.add(disp);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static final String SHARE_CODE_PREFIX = "ATTM1:";
    private static final String DEFAULT_CONFIG_SHARE_CODE = "ATTM1:H4sIAAAAAAAA/80c23LbNva9X4HRTGeSae2V5FvcN1m+yBtfNJISt9vtZGAKkrAmCRUEbSud/PueA5AUAIJy2t1YzUOb4ADgAc79Av3xHSEtGin+yIZSzHjMWj+R1pTNaB6r1o9raJ8qNhdydZlO2TPM6WjYTHKWTk94On3PVjB6bIZz/lHEeYJ7dXbb1swMRn79TQ/cc/PPP77ofy5EPL0WU2bNiGJYoiYLpjf6A4Y0NhEMlljovXFqnimR9DTsLKX3MZsCVMmcBSYMctyvvXuw9+5or7sfmDGmSs84LmBLmrL4dkkjrlZm6fHh/tG7EnxPo4e5FHk6PeWJ+915zscRjZlzbeZs0cNFzs21dQ/Lg8xiQRVP5ye5UiJdH2VG44wF54z5ZzxOd3+3todKfx7B34Q5S7cO/mUN3j8swIAwniQLXiNcBI8MzjvlUSSDi5PsNh0BC7EsK1YA0FA2EdM81nQtSNjjCellGc9UNQajLHRWGH9wvlYwjjvCngGvaWBtxhSeNLO+A6MTKudMaUarBmF4GNMVk1mrGvvtx/WaPtKL9DR5nW9UsDHwD+UpeZNkb2HS3kG7JIiedArHpWmEpNrbPbAA57cfkS/eudMHQvLPIlU0JuMl00fbd5Z9ZFLxyAJ3nfXjRAi1SA05uruHFgivf8D4fGF4/PDIgg0lhw9rJm/1pciyBeWyZe+rJJ0xciKEpt6aNTT0GpQGXwqehmA8koJci0cQ51Rl9Ql3jC5FSm7TeBW45Dsax6S/YNFDfeVl+sgzfq91l79uSPOMwaakB2pMpBZ34p8v+v9fCk7uJfegcSK2JbYsFF2rv5AiofatT+BGCVw9S+dqsVaq5dUIGU/JJHjroMlyiUKe6mU2B51I5AFkkYqcLg9OeMII6mRECkWbKRupvlaYBGfh3geHbXd5fxXFrGLPdy7KjKoFk7jxZAHahjlMdi7mcNqVsUW3s5nz1ZhRSe7AGsnAaRXA1ueq3dR4CQKKk7KgGIt8upaMznFIoshJzNJp4MsPKzLSB+3su9eAkAvJmCZApw47ibU56h4cOCC8A7Nh11uEkGrDo/oqe8Mwm6eKA8m3pH1LhhoxkOiV5t1WGE0p6eqq0UrYBPgGaGqrXWOgk8rSk7U7sO/TQAtrwb7XPGUR6ExXdEQsZCVa/RVNd5BqwNaPzNG2Qqpq2h2fgvCHkak+N15QuSR9mkV06mxlHBtyQrXQ3eYgP+RsOnc/l89m/Hm92YmEL6CltPdJeaL1SSXZnX3n+CPxBCC4m3Re0ygDPmVk8OEUz1T4BJ4cfXq2PJbjjg1ZrSHtbhPHiKdsO2xt2feuJ+TGQes0imOuBIH/LLaD+JBm2ZOQOL3VU0ryPMGhTnevQSwR3RHLlvQp3a4GOS2ilGY0x0tprOKrYRlAYiJEvGUUPiynhcF8fUWqEWh03ACrR3Bi34CafFvTtnrpqXhKIWIJ2NwbofhsRUAVmfNtdO1gq75cgYy+Ki1s/QtRdOmIaXRsrYpOL7lBz+YsZcmqflY9TEY0nbOaM2XiGdCp9yG3BsKaiJFTBtFN3ZxJRh8aYHoUvzgVSQ1YIrK3e9x2/uzbO9CEzhk4iJr0jY75ex7H9QMPuCJrgnnAU5ED2ciELuuwYhHYZ8UTUL0y8O0xj9EYDhidgiN0X99Eu0jgpD6k64DWZ8zxE1fRomHtOOcRn7I6FBgdNIJiScA7VWKJF3JG1UusfBavIBDbkqVbpTThEdHCG7GlIm9OmKJv62c9j9GXBm8E7GIMNmPn7PecLwP0MFzGP5fyEbgzM6WMrr3g+po+exM6XY9hGcNvG16vJu3t1fRNgtIyXqVRgOt4hneMCudCu13BIAK4fexlgTTEBBbklEM88xM5cv0iAyul6tA7HGAE4dcOikQ55WC3613QqQTuOTXushvoTcR8Dmhjlu4n8uvN7c3ZbwHMP1FmJr5nq76xsDudDS4LorUdBvwr+RsQ1nRO1mrLITtPrKvv+ldvEjR7h+3aosuU9Lis3fdG7TB+okuCnntAccCWpW9zxebcCRkQWHrce3VUTHSKqHiSAZxxjqmTIGf0wTWZgn2tBMJfrYUBMXbkxhObscohGohpgOmHwJRM4oTMwH2u04YPdN6NSC9iozBrmZ+NeaFmgbucp0IC+arEswcvzObZeFiHoULDbB/5d95udw9Jwew+LZdosbs7QxGwQ18rdcmfkrohfDHuU8Nalez9/2VMf4Jcgp0KuSt3fTJcrDIe4arWR5qCCXcSVmZ5wTToAGi+6daU9tqG6El1/h2AYtzRfE+uWMgJxFE3NWYz+N4p+chigYE66Ysk5C5oTK9pmoPPMFkUAWTNQAllgt5SPo0H0fKlfsQemQyk4T4tK7p9JaFR6rYcXmkny8nLcZmpiim0F+OkD1gk0mkz3Ljz2ikMCTKs5WWK1lHshaBeiScyGIbV+2CItGMZVpHqTDSRfBmzcSzUbcoudaTbagLfUJOEDU+YPIlN6wH8wnpAciMGekK1RyN3mLvdKnvULJS2E9dMLYQ+3+1stoB9CfA7eXP+1p6p/TlGdUK+IfrQHp0/Zb9m2nov7eFN2PPcLhqrhcs53XoE2o9FtjG4PAEN81AYki1QpPJqXNxNeFzu0Yz4LagscztbwL3KNd4wINMwhxV/KVFqkvNVStL1oM/BPBG7fNux62FXPGXkIhZPATdAYp0CPUeD2QYe6C+o+qB4vKX0o86sIg4BzYp5hfsVKf3jeh7FwEs22nezC9dg56zCWR1CenHQ5jU6XqdcskiBqsgyMAWh8Br2BaNPE6zVhDxlLAKlZJ3/DnhfPGGZoskyZM3PnhXDuyUDjqXrQLrFlHRR9sUyAEa1cHGxkR1wA+2svSY/1HDALIcp52+HLT9cEr8TpIBorMhktSyk/8kW54Y1wyKk8naCWwYXDrYyJQffScewIlQr1AEaKftaAmIBQdz6UL5m0L0X9fEP6UOKARU4mwmtGDPMImV9/Yctq94R3pvt7NIpzwO++GQBPF3VVYNxJJj/0F33JaYuwFNfkfOYZoGwuPDx0N2PiwJsLdjCXD5EDFMeUZDa+gytA+8WLCWX0zgQrtkWYD9IklPAjUwk5VtKEo9ZPKvjvVbcviJrVLGe3dSVescDA9fIrli5FcxrYQp82qgGhUpf1JjNG1o5NPhUhEBXSN3mPa/KOK69e3QQphGaZJAvIV9XqblYmATsgMVLt6zyjeonZW4klIeGqIw9CRnKsf+JvOqGIL02xfWiPzHrLr4iut2an1yKg/b1bHdgPCRGYKoWnLsFV46DWfR2HLq+UdWG4bW+NPR04Id1yiPNjB5yDZl2RF0lu1dTkX8u7TlCP0faon7oVevNhOYkmaSRpXuCBD2HWwA7+g3iUac02aAyg+1viNJn9iLWsRAPW8G6ZMUBRp2+QAMLyCkZwrWHhPYyxRQTKX2hWmlLMxd/NAzWbZBBzNFYKbxttB2s84c3QiY0Dic7QJ9UjcJ1JP8+PUDdtivqgHdEl+tWmiJiCTTUQHCKvTglR/QgVD3RMY1N1AXmvsB/CjlXdstMu2O7ZU7LzLvg/V7lEPS9hhlDTicTbMkI1Qk2VEUQhBC9mMUQOULghqmyEPOb4VbXdWe/iRF0UwyVB1yicCNSx4AUjLypFBAjLb7CgGJ6cCiFgqvYilgUjZ9llvKauea0QK3ZpowjSRMspI4jIdm9oDIQwGtnfvzAS4qFb0IUX1mnlbfkDwImupZBm2jySkgYe74dlX4WV63djoeCDqrFIFqFTsnZbAZcknkAnUktM5IO6JRK4xd5o5ruztgNdpZQd+yOY78x6lDpf1Pn0knV12g5Ug08p/gMQ9AiKfa3NkteoTiNFuDlDkXGy0akE6FQlkc65raDsXXX+EFNF04EzTSZXR0Igj+Xup2cBsyUafkkptoZ8jQ1GYZiGYAVQq4TjS81jb5rsoDH+wd2p1InSN0hxWcV9nOV1xWhx5AAmSZph2l7CjOjDV7/hD2rXLLaPjrj5O4DQ0+pJ1Iijql0x7TcuEM6kE/d1BExQYw7MtTvQZyh0UIk97mHyjgVT7OYPnjLsV3fE1jJaQpMtDHk6WnXsroJj4NLEWo7aayys6mE+nbLFBms2/VNuHl6UPpy3vIR5ek9+HE61AytNu84+iDCaEPcOM3AxktpiuBeZq6EUnBATHa9EO+ifa829VzIiIXcFAO+4jOmzLuO7oEX2xrOW6MZhFaIdsPQGqLnErTQWOSIVn1BI7oF3MK30/V6w5B/VFUZau/utZs7Fi8kfSwVp9MHZBJil+kMAnsTR3up0VyC64e998F3J7eYEI5jnpVk4ZGIFu5zmlLzrGdujrpN3D+iU7qdvt7/ITjSetxYkbqYGGB/YcgZBFbNWn4uY6dYXDjjrVov/ks9QbryBDaRmKgsoAMwEtOXju8YAlYOlAs+cBiZPhL33E6k1vY6Z5veOuwfhi2V0XN2l+tWHg+UTJsD04ayutUMO93s0q0PsV8fDAJVxDa/gZstZv2j7Cn2np6cAfWw0acJF531aMajJxMhQV1gOLGe5NWSr8W9DcViaZA8pkGol2+rS/eFbKFjUHXnuGvvRaZ4o4V9uRmqKOfYz0l72mTX55TC3N098qgdfhmL8Xp/OK4bQc0gBuDStbN7/EOlE8jF+qWAzYOAJj6nzZr6DPHh6jl/DqiMqvuyfPF0WGsGLVoYi54u3/FdgL6cLwi+cA25BUGdFeY5XSIb6YeaW82wjxPXXcTuCJAX8uZ73WXqeRQjFjOasaYmHZ04KroDvSeZE9Aca/7ZbzbsJnFEBlyFblg3oZrLMzQMTnD7J4IEcFpKt1nhWOB73g0oGtv193YaOgeelZDWO0c8KbhcFzF1IpqWV8fp/Z5Tgm1D9pyi7QuiVOJcWFH59a29Ngt1scUI+Z7HaHDsx55cR7+huNa4zCGnQrO4FXF7is12Gw73bC1p+wndw3BNWx9qS+Gs29014vf3Iq1TqySCphoxD1Xd7kg4wboy7FV6dE9qVSyptfro2qTzewUNt8Tncya/yavor6gH/ZXantsX7/c6FH31ug8pcC+VOfwegMeupBWpbqfl/8Bvy0YXfYNO1xaAoFUNJYA1cJBLVfx4QC2Pv+AMQ2Hr1WCQah8uNzU3fWNd9lJv09CUM4LdFxmWfKzVtsegK3tkrSk7B41xgpn6T67CXTfmd0kaGuTM84QG6AC8HdkEHEcSQtQmKIavdJk1bv2erZY6S7jx0003az7dAK22tuFBxvnI2ZPWO1tq9LnGX4oZYKTxc8vPJaxhv2yA/asGu53NmrasQPUdK1CxoXtd35U/4rM0Pw5V1nycH4jKYqHOi1+OolG0+5+s0PItsM6qt/HHpdYzxqFdvvvyX0XG4WuhSgAA";

    private static JsonObject decodeShareCode(String code) {
        if (code == null) {
            return null;
        }
        String trimmed = code.trim();
        if (!trimmed.startsWith(SHARE_CODE_PREFIX)) {
            return null;
        }
        try {
            byte[] compressed = Base64.getDecoder().decode(trimmed.substring(SHARE_CODE_PREFIX.length()));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
                byte[] buf = new byte[1024];
                int n;
                int total = 0;
                while ((n = gis.read(buf)) > 0) {
                    total += n;
                    if (total > 512 * 1024) {
                        return null;
                    }
                    out.write(buf, 0, n);
                }
            }
            JsonElement el = JsonParser.parseString(out.toString(StandardCharsets.UTF_8));
            return (el != null && el.isJsonObject()) ? el.getAsJsonObject() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean exportProfileToClipboard(String cfgName) {
        try {
            Path targetPath = resolveSlotFilePath(sanitizeConfigName(cfgName));
            JsonObject obj = (targetPath != null && Files.exists(targetPath))
                    ? readJsonFileOrEmpty(targetPath)
                    : serializeFullClientConfig();
            if (obj == null || obj.size() == 0) {
                return false;
            }
            byte[] rawBytes = CONFIG_GSON.toJson(obj).getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
                gzip.write(rawBytes);
            }
            String code = SHARE_CODE_PREFIX + Base64.getEncoder().encodeToString(baos.toByteArray());
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.keyboardHandler != null) {
                mc.keyboardHandler.setClipboard(code);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private boolean importProfileFromClipboard() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.keyboardHandler == null) {
                return false;
            }
            String clip = mc.keyboardHandler.getClipboard();
            if (clip == null) {
                return false;
            }
            clip = clip.trim();
            if (!clip.startsWith(SHARE_CODE_PREFIX)) {
                return false;
            }
            byte[] compressed = Base64.getDecoder().decode(clip.substring(SHARE_CODE_PREFIX.length()));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
                byte[] buf = new byte[1024];
                int n;
                int total = 0;
                while ((n = gis.read(buf)) > 0) {
                    total += n;
                    if (total > 512 * 1024) {
                        return false;
                    }
                    out.write(buf, 0, n);
                }
            }
            String jsonStr = out.toString(StandardCharsets.UTF_8);
            JsonElement el = JsonParser.parseString(jsonStr);
            if (el == null || !el.isJsonObject()) {
                return false;
            }
            JsonObject root = el.getAsJsonObject();
            String targetName = sanitizeConfigName(configInputText);
            if (targetName.isEmpty()) {
                targetName = activeConfigName != null && !activeConfigName.isEmpty() ? activeConfigName : "default";
            }
            boolean ok = applyConfigJsonObject(root);
            if (ok) {
                saveNamedConfig(targetName);
                configInputText = "";
                setConfigStatus("Imported share code -> '" + targetName + "'");
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void submitConfigSaveFromInput() {
        String name = sanitizeConfigName(configInputText);
        if (name.isEmpty()) {
            // Auto-pick next free slot name: aav, aab, aan
            Path dir = getConfigDirPath();
            for (int i = 1; i < CONFIG_SLOT_FILES.length; i++) {
                if (!Files.exists(dir.resolve(CONFIG_SLOT_FILES[i]))) {
                    name = CONFIG_SLOT_FILES[i].replace(".json", "");
                    break;
                }
            }
            if (name.isEmpty()) {
                name = activeConfigName != null && !activeConfigName.isEmpty() ? activeConfigName : "default";
            }
        }
        if (saveNamedConfig(name)) {
            Path savedPath = resolveSlotFilePath(name);
            String fn = savedPath.getFileName() != null ? savedPath.getFileName().toString() : "acc.json";
            configInputText = "";
            setConfigStatus("Saved '" + name + "' -> config/" + fn);
            SoundUtil.playTogglePop(true);
        }
    }

    private void enqueueConfigsTopInputBar(int mouseX, int mouseY) {
        int barY = winY + 42;
        int barH = 24;

        Component reloadComp = Component.literal("Reload").withStyle(nunitoRegularStyle);
        int reloadLabelW = this.font.width(reloadComp);
        configReloadBtnW = Math.max(54, reloadLabelW + 18);
        configReloadBtnH = barH;
        configReloadBtnX = listRight - configReloadBtnW;
        configReloadBtnY = barY;

        Component importComp = Component.literal("Import").withStyle(nunitoRegularStyle);
        int importLabelW = this.font.width(importComp);
        configImportBtnW = Math.max(52, importLabelW + 16);
        configImportBtnH = barH;
        configImportBtnX = configReloadBtnX - configImportBtnW - 6;
        configImportBtnY = barY;

        Component saveComp = Component.literal("Save").withStyle(nunitoRegularStyle);
        int saveLabelW = this.font.width(saveComp);
        configSaveBtnW = Math.max(46, saveLabelW + 16);
        configSaveBtnH = barH;
        configSaveBtnX = configImportBtnX - configSaveBtnW - 6;
        configSaveBtnY = barY;

        configInputBoxX = listLeft;
        configInputBoxY = barY;
        configInputBoxW = Math.max(96, configSaveBtnX - configInputBoxX - 6);
        configInputBoxH = barH;

        int inputBg = configInputFocused ? COLOR_SEARCH_BG_FOCUSED : COLOR_SEARCH_BG;
        drawRoundedRect(configInputBoxX, configInputBoxY, configInputBoxW, configInputBoxH, SEARCH_BAR_RADIUS, inputBg);

        String displayInput;
        int inputTextCol;
        if (configInputText.isEmpty() && !configInputFocused) {
            displayInput = "Enter config name...";
            inputTextCol = COLOR_TEXT_DIMMED_GRAY;
        } else {
            boolean blink = (System.currentTimeMillis() / 500L) % 2L == 0L;
            displayInput = configInputText + (configInputFocused && blink ? "|" : "");
            inputTextCol = COLOR_TEXT_BRIGHT_WHITE;
        }
        if (!displayInput.equals(lastRenderedConfigInputString)) {
            lastRenderedConfigInputString = displayInput;
            cachedConfigInputComponent = Component.literal(displayInput).withStyle(nunitoRegularStyle);
        }
        enqueueComponentText(cachedConfigInputComponent, configInputBoxX + 10, configInputBoxY + 7, inputTextCol);

        boolean saveHover = isHovered(mouseX, mouseY, configSaveBtnX, configSaveBtnY, configSaveBtnW, configSaveBtnH);
        int saveBg = saveHover ? 0xFFE2E6F5 : COLOR_PILL_ACTIVE_BG;
        drawRoundedRect(configSaveBtnX, configSaveBtnY, configSaveBtnW, configSaveBtnH, CATEGORY_PILL_RADIUS, saveBg);
        enqueueComponentText(
                saveComp,
                configSaveBtnX + (configSaveBtnW - saveLabelW) / 2,
                configSaveBtnY + 7,
                COLOR_PILL_ACTIVE_TEXT
        );

        boolean importHover = isHovered(mouseX, mouseY, configImportBtnX, configImportBtnY, configImportBtnW, configImportBtnH);
        int importBg = importHover ? ClientThemeManager.getAccentWithAlpha(0.42F) : COLOR_BIND_BG;
        drawRoundedRect(configImportBtnX, configImportBtnY, configImportBtnW, configImportBtnH, CATEGORY_PILL_RADIUS, importBg);
        enqueueComponentText(
                importComp,
                configImportBtnX + (configImportBtnW - importLabelW) / 2,
                configImportBtnY + 7,
                COLOR_TEXT_BRIGHT_WHITE
        );

        boolean reloadHover = isHovered(mouseX, mouseY, configReloadBtnX, configReloadBtnY, configReloadBtnW, configReloadBtnH);
        int reloadBg = reloadHover ? COLOR_BIND_BG_HOVER : COLOR_BIND_BG;
        drawRoundedRect(configReloadBtnX, configReloadBtnY, configReloadBtnW, configReloadBtnH, CATEGORY_PILL_RADIUS, reloadBg);
        enqueueComponentText(
                reloadComp,
                configReloadBtnX + (configReloadBtnW - reloadLabelW) / 2,
                configReloadBtnY + 7,
                COLOR_TEXT_BRIGHT_WHITE
        );
    }

    private void renderConfigsListPanel(GuiGraphics guiGraphics, float dt, int mouseX, int mouseY) {
        refreshSavedConfigList(false);

        int statusOffset = 0;
        if (!configStatusMessage.isEmpty() && System.currentTimeMillis() < configStatusExpireMs) {
            Component st = Component.literal(configStatusMessage).withStyle(nunitoRegularStyle);
            enqueueComponentText(st, listLeft + 4, listTop + 4, 0xFF9BE5A8);
            statusOffset = 18;
        }

        int cfgRowH = 40;
        int totalH = statusOffset + cachedConfigNames.size() * cfgRowH;
        configMaxScrollOffset = Math.max(0.0F, (float) (totalH - listHeight));
        configTargetScrollOffset = Mth.clamp(configTargetScrollOffset, 0.0F, configMaxScrollOffset);
        configScrollOffset += (configTargetScrollOffset - configScrollOffset) * Math.min(1.0F, dt * 16.0F);
        configScrollOffset = Mth.clamp(configScrollOffset, 0.0F, configMaxScrollOffset);

        int scrollInt = Math.round(configScrollOffset);
        for (int i = 0; i < cachedConfigNames.size(); i++) {
            String cfgName = cachedConfigNames.get(i);
            int rowTop = listTop + statusOffset + i * cfgRowH - scrollInt;
            int rowBottom = rowTop + cfgRowH;
            if (rowBottom < listTop || rowTop > listBottom) {
                continue;
            }

            boolean isActive = cfgName.equalsIgnoreCase(activeConfigName);
            boolean rowHover = isHovered(mouseX, mouseY, listLeft, rowTop, rowWidth, cfgRowH - 4);
            int rimCol = isActive ? ClientThemeManager.getAccentWithAlpha(0.40F) : (rowHover ? 0x36FFFFFF : 0x20FFFFFF);
            drawRoundedRect(listLeft - 1, rowTop - 1, rowWidth + 2, cfgRowH - 2, ROW_AND_SEARCH_RADIUS + 1, rimCol);
            int rowBg = rowHover ? 0xBE1E2534 : (isActive ? 0xB21A2232 : 0x96161B25);
            drawRoundedRect(listLeft, rowTop, rowWidth, cfgRowH - 4, ROW_AND_SEARCH_RADIUS, rowBg);
            drawRoundedRect(listLeft + 1, rowTop + 1, rowWidth - 2, (cfgRowH - 6) / 2, Math.max(2, ROW_AND_SEARCH_RADIUS - 1), 0x0CFFFFFF);

            String label = isActive ? (cfgName + "  (Active)") : cfgName;
            Component nameComp = Component.literal(label).withStyle(HudManager.getBoldStyle());
            enqueueComponentText(nameComp, listLeft + 12, rowTop + 7, isActive ? COLOR_TEXT_BRIGHT_WHITE : 0xFFD6DCE8);

            Path slotPath = resolveSlotFilePath(cfgName);
            String fileNameOnly = slotPath != null && slotPath.getFileName() != null ? slotPath.getFileName().toString() : "acc.json";
            String sub = "Saved in config/" + fileNameOnly;
            Component subComp = Component.literal(sub).withStyle(nunitoRegularStyle);
            enqueueComponentText(subComp, listLeft + 12, rowTop + 20, COLOR_TEXT_DIMMED_GRAY);

            boolean isDefault = "default".equalsIgnoreCase(cfgName);
            int rightX = listLeft + rowWidth - 10;
            int btnH = 18;
            int btnY = rowTop + (cfgRowH - 4 - btnH) / 2;

            if (!isDefault) {
                int delW = 24;
                int delX = rightX - delW;
                boolean delHover = isHovered(mouseX, mouseY, delX, btnY, delW, btnH);
                drawRoundedRect(delX, btnY, delW, btnH, 6, delHover ? 0xCCF05454 : 0x66D64545);
                Component delComp = Component.literal("X").withStyle(nunitoRegularStyle);
                enqueueComponentText(delComp, delX + (delW - this.font.width(delComp)) / 2, btnY + 5, COLOR_TEXT_BRIGHT_WHITE);
                rightX = delX - 6;
            }

            int copyW = 40;
            int copyX = rightX - copyW;
            boolean copyHover = isHovered(mouseX, mouseY, copyX, btnY, copyW, btnH);
            drawRoundedRect(copyX, btnY, copyW, btnH, 6, copyHover ? ClientThemeManager.getAccentWithAlpha(0.42F) : COLOR_BIND_BG);
            Component copyComp = Component.literal("Copy").withStyle(nunitoRegularStyle);
            enqueueComponentText(copyComp, copyX + (copyW - this.font.width(copyComp)) / 2, btnY + 5, COLOR_TEXT_BRIGHT_WHITE);
            rightX = copyX - 6;

            int saveW = 42;
            int saveX = rightX - saveW;
            boolean saveHover = isHovered(mouseX, mouseY, saveX, btnY, saveW, btnH);
            drawRoundedRect(saveX, btnY, saveW, btnH, 6, saveHover ? COLOR_BIND_BG_HOVER : COLOR_BIND_BG);
            Component saveComp = Component.literal("Save").withStyle(nunitoRegularStyle);
            enqueueComponentText(saveComp, saveX + (saveW - this.font.width(saveComp)) / 2, btnY + 5, COLOR_TEXT_BRIGHT_WHITE);
            rightX = saveX - 6;

            int loadW = 44;
            int loadX = rightX - loadW;
            boolean loadHover = isHovered(mouseX, mouseY, loadX, btnY, loadW, btnH);
            drawRoundedRect(loadX, btnY, loadW, btnH, 6, loadHover ? 0xFFE2E6F5 : COLOR_PILL_ACTIVE_BG);
            Component loadComp = Component.literal("Load").withStyle(nunitoRegularStyle);
            enqueueComponentText(loadComp, loadX + (loadW - this.font.width(loadComp)) / 2, btnY + 5, COLOR_PILL_ACTIVE_TEXT);
        }

        flushBatchedRenderPasses(guiGraphics);
    }

    private void handleConfigsTabClick(int mouseX, int mouseY, boolean leftClicked, boolean rightClicked) {
        if (!leftClicked && !rightClicked) {
            return;
        }
        if (isHovered(mouseX, mouseY, configInputBoxX, configInputBoxY, configInputBoxW, configInputBoxH)) {
            configInputFocused = true;
            friendInputFocused = false;
            searchFocused = false;
            SoundUtil.playClick();
            return;
        } else {
            configInputFocused = false;
        }

        if (leftClicked && isHovered(mouseX, mouseY, configSaveBtnX, configSaveBtnY, configSaveBtnW, configSaveBtnH)) {
            submitConfigSaveFromInput();
            return;
        }

        if (leftClicked && isHovered(mouseX, mouseY, configImportBtnX, configImportBtnY, configImportBtnW, configImportBtnH)) {
            if (importProfileFromClipboard()) {
                SoundUtil.playTogglePop(true);
            } else {
                setConfigStatus("Clipboard has no valid ATTM1: share code");
                SoundUtil.playTogglePop(false);
            }
            return;
        }

        if (leftClicked && isHovered(mouseX, mouseY, configReloadBtnX, configReloadBtnY, configReloadBtnW, configReloadBtnH)) {
            refreshSavedConfigList(true);
            loadNamedConfig(activeConfigName);
            setConfigStatus("Reloaded '" + activeConfigName + "'");
            SoundUtil.playClick();
            return;
        }

        if (leftClicked && isHovered(mouseX, mouseY, listLeft, listTop, listRight - listLeft, listHeight)) {
            refreshSavedConfigList(false);
            int statusOffset = (!configStatusMessage.isEmpty() && System.currentTimeMillis() < configStatusExpireMs) ? 18 : 0;
            int cfgRowH = 40;
            int scrollInt = Math.round(configScrollOffset);
            for (int i = 0; i < cachedConfigNames.size(); i++) {
                String cfgName = cachedConfigNames.get(i);
                int rowTop = listTop + statusOffset + i * cfgRowH - scrollInt;
                int rowBottom = rowTop + cfgRowH;
                if (rowBottom < listTop || rowTop > listBottom) {
                    continue;
                }
                boolean isDefault = "default".equalsIgnoreCase(cfgName);
                int rightX = listLeft + rowWidth - 10;
                int btnH = 18;
                int btnY = rowTop + (cfgRowH - 4 - btnH) / 2;

                if (!isDefault) {
                    int delW = 24;
                    int delX = rightX - delW;
                    if (isHovered(mouseX, mouseY, delX, btnY, delW, btnH)) {
                        deleteNamedConfig(cfgName);
                        setConfigStatus("Deleted '" + cfgName + "'");
                        SoundUtil.playTogglePop(false);
                        return;
                    }
                    rightX = delX - 6;
                }

                int copyW = 40;
                int copyX = rightX - copyW;
                if (isHovered(mouseX, mouseY, copyX, btnY, copyW, btnH)) {
                    if (exportProfileToClipboard(cfgName)) {
                        setConfigStatus("Copied share code for '" + cfgName + "'");
                        SoundUtil.playTogglePop(true);
                    } else {
                        setConfigStatus("Could not copy '" + cfgName + "'");
                    }
                    return;
                }
                rightX = copyX - 6;

                int saveW = 42;
                int saveX = rightX - saveW;
                if (isHovered(mouseX, mouseY, saveX, btnY, saveW, btnH)) {
                    if (saveNamedConfig(cfgName)) {
                        setConfigStatus("Saved '" + cfgName + "'");
                        SoundUtil.playTogglePop(true);
                    }
                    return;
                }
                rightX = saveX - 6;

                int loadW = 44;
                int loadX = rightX - loadW;
                if (isHovered(mouseX, mouseY, loadX, btnY, loadW, btnH)) {
                    if (loadNamedConfig(cfgName)) {
                        setConfigStatus("Loaded '" + cfgName + "'");
                        SoundUtil.playTogglePop(true);
                    }
                    return;
                }
            }
        }
    }

    private JsonObject serializeFullClientConfig() {
        JsonObject root = new JsonObject();
        root.addProperty("activeProfile", activeConfigName != null ? activeConfigName : "default");
        root.addProperty("activeCategoryIndex", activeCategoryIndex);
        root.addProperty("friendBindKey", FriendManager.getFriendBindKey());
        if (clientTabUiVolumeEntry != null && clientTabUiVolumeEntry.setting instanceof NumberSetting volNs) {
            root.addProperty("uiVolume", volNs.getValue());
        }

        // Save FriendManager entries (uuid, username, alias)
        root.add("friends", FriendManager.toFriendsJsonArray());

        // Save ALL modules (enabled state, keybinds, expanded state, and every setting)
        JsonObject modulesObj = new JsonObject();
        for (CachedModuleRow row : allModuleRows) {
            if (row == null || row.module == null || row.name == null) {
                continue;
            }
            JsonObject mObj = new JsonObject();
            if (!isActionMacroRow(row)) {
                mObj.addProperty("enabled", row.module.isEnabled());
            }
            int effKey = resolveEffectiveBindKey(row);
            mObj.addProperty("key", effKey);
            mObj.addProperty("bind", effKey);
            mObj.addProperty("expanded", row.expanded);

            JsonObject settingsObj = new JsonObject();
            for (CachedSettingEntry se : row.settings) {
                if (se == null || se.setting == null || se.name == null) {
                    continue;
                }
                if (se.type == 0 && se.setting instanceof BooleanSetting bs) {
                    Object raw = ((Setting<?>) bs).getValue();
                    boolean bVal = (raw instanceof Boolean b) ? b : (raw instanceof Number n && n.intValue() > 0);
                    settingsObj.addProperty(se.name, bVal);
                } else if (se.type == 1 && se.setting instanceof NumberSetting ns) {
                    settingsObj.addProperty(se.name, ns.getValue());
                } else if (se.type == 2 && se.setting instanceof ModeSetting ms) {
                    if (ms.getValue() != null) {
                        settingsObj.addProperty(se.name, ms.getValue());
                    }
                } else if (se.type == 3 && se.setting instanceof MultiModeSetting mms) {
                    JsonArray arr = new JsonArray();
                    for (String opt : se.modeOptions) {
                        if (mms.isSelected(opt)) {
                            arr.add(opt);
                        }
                    }
                    settingsObj.add(se.name, arr);
                } else if (se.type == 4 && se.setting instanceof StringSetting ss) {
                    settingsObj.addProperty(se.name, ss.getValue() != null ? ss.getValue() : "");
                } else if (se.type == 5 && se.setting instanceof RangeSetting rs) {
                    settingsObj.add(se.name, rs.toJson());
                }
            }
            // Fallback pass over module.getSettings() so hidden/position settings (e.g. HUD xRatio/yRatio) are also saved
            try {
                List<Setting<?>> rawAll = row.module.getSettings();
                if (rawAll != null) {
                    for (Setting<?> s : rawAll) {
                        if (s == null || s.getName() == null || settingsObj.has(s.getName())) {
                            continue;
                        }
                        if (s instanceof BooleanSetting bs) {
                            Object raw = ((Setting<?>) bs).getValue();
                            boolean bVal = (raw instanceof Boolean b) ? b : (raw instanceof Number n && n.intValue() > 0);
                            settingsObj.addProperty(s.getName(), bVal);
                        } else if (s instanceof NumberSetting ns) {
                            settingsObj.addProperty(s.getName(), ns.getValue());
                        } else if (s instanceof ModeSetting ms && ms.getValue() != null) {
                            settingsObj.addProperty(s.getName(), ms.getValue());
                        } else if (s instanceof StringSetting ss) {
                            settingsObj.addProperty(s.getName(), ss.getValue() != null ? ss.getValue() : "");
                        } else if (s instanceof RangeSetting rs) {
                            settingsObj.add(s.getName(), rs.toJson());
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            mObj.add("settings", settingsObj);
            modulesObj.add(row.name, mObj);
        }
        JsonObject clientObj = new JsonObject();
        clientObj.addProperty("accentIndex", ClientThemeManager.getAccentIndex());
        clientObj.addProperty("customAccentEnabled", ClientThemeManager.isCustomAccentEnabled());
        clientObj.addProperty("customAccentHue", ClientThemeManager.getCustomAccentHue());
        clientObj.addProperty("customAccentSat", ClientThemeManager.getCustomAccentSat());
        clientObj.addProperty("panelOpacity", ClientThemeManager.getPanelOpacity());
        clientObj.addProperty("backgroundDim", ClientThemeManager.isBackgroundDimEnabled());
        clientObj.addProperty("guiScaleIndex", ClientThemeManager.getGuiScaleIndex());
        clientObj.addProperty("clickGuiKey", ClientThemeManager.getClickGuiKey());
        clientObj.addProperty("floatingButtonEnabled", ClientThemeManager.isFloatingButtonEnabled());
        clientObj.addProperty("floatingButtonSize", ClientThemeManager.getFloatingButtonSize());
        clientObj.addProperty("floatingBtnXRatio", ClientThemeManager.getFloatingBtnXRatio());
        clientObj.addProperty("floatingBtnYRatio", ClientThemeManager.getFloatingBtnYRatio());
        clientObj.addProperty("uiSoundsEnabled", ClientThemeManager.isUiSoundsEnabled());
        clientObj.addProperty("panicKey", CleanStateManager.getPanicKey());
        clientObj.addProperty("restoreOnRePress", CleanStateManager.isRestoreOnRePress());
        JsonObject bindsObj = new JsonObject();
        for (CachedModuleRow row : allModuleRows) {
            if (row == null || row.name == null) continue;
            int effKey = resolveEffectiveBindKey(row);
            if (effKey != -1 && effKey != 0 && effKey != GLFW.GLFW_KEY_UNKNOWN) {
                bindsObj.addProperty(row.name, effKey);
            }
        }
        root.add("binds", bindsObj);
        root.add("holdModes", BindModeManager.toHoldModesJsonArray());
        root.add("clientTheme", clientObj);
        root.add("modules", modulesObj);
        return root;
    }

    private boolean applyConfigJsonObject(JsonObject root) {
        if (root == null || allModuleRows == null || allModuleRows.length == 0) {
            return false;
        }
        if (root.has("activeProfile") && root.get("activeProfile").isJsonPrimitive()) {
            String prof = sanitizeConfigName(root.get("activeProfile").getAsString());
            if (!prof.isEmpty()) {
                activeConfigName = prof;
            }
        }
        if (root.has("activeCategoryIndex") && root.get("activeCategoryIndex").isJsonPrimitive()) {
            int idx = root.get("activeCategoryIndex").getAsInt();
            activeCategoryIndex = Mth.clamp(idx, 0, CATEGORY_PILLS.length - 1);
        }
        Integer loadedFriendBind = (root.has("friendBindKey") && root.get("friendBindKey").isJsonPrimitive())
                ? root.get("friendBindKey").getAsInt() : null;
        JsonArray loadedFriendsArr = (root.has("friends") && root.get("friends").isJsonArray())
                ? root.getAsJsonArray("friends") : null;
        if (loadedFriendBind != null || loadedFriendsArr != null) {
            FriendManager.applyFriendsFromJson(loadedFriendsArr, loadedFriendBind);
        }
        if (root.has("uiVolume") && clientTabUiVolumeEntry != null && clientTabUiVolumeEntry.setting instanceof NumberSetting volNs) {
            volNs.setValue(Mth.clamp(root.get("uiVolume").getAsDouble(), volNs.getMin(), volNs.getMax()));
            updateCachedSliderStringIfNeeded(clientTabUiVolumeEntry);
        }
        if (root.has("holdModes") && root.get("holdModes").isJsonArray()) {
            BindModeManager.loadHoldModesJsonArray(root.getAsJsonArray("holdModes"));
        } else {
            BindModeManager.clearHoldModes();
        }
                if (root.has("clientTheme") && root.get("clientTheme").isJsonObject()) {
            JsonObject co = root.getAsJsonObject("clientTheme");
            if (co.has("accentIndex") && co.get("accentIndex").isJsonPrimitive()) {
                ClientThemeManager.setAccentIndex(co.get("accentIndex").getAsInt());
            }
            if (co.has("customAccentEnabled") && co.get("customAccentEnabled").isJsonPrimitive()
                    && co.get("customAccentEnabled").getAsBoolean()
                    && co.has("customAccentHue") && co.get("customAccentHue").isJsonPrimitive()) {
                float hue = co.get("customAccentHue").getAsFloat();
                float sat = (co.has("customAccentSat") && co.get("customAccentSat").isJsonPrimitive())
                        ? co.get("customAccentSat").getAsFloat()
                        : 0.90F;
                ClientThemeManager.setCustomAccentHsb(hue, sat);
            }
            if (co.has("panelOpacity") && co.get("panelOpacity").isJsonPrimitive()) {
                ClientThemeManager.setPanelOpacity(co.get("panelOpacity").getAsFloat());
            }
            if (co.has("backgroundDim") && co.get("backgroundDim").isJsonPrimitive()) {
                ClientThemeManager.setBackgroundDimEnabled(co.get("backgroundDim").getAsBoolean());
            }
            if (co.has("guiScaleIndex") && co.get("guiScaleIndex").isJsonPrimitive()) {
                ClientThemeManager.setGuiScaleIndex(co.get("guiScaleIndex").getAsInt());
            }
            if (co.has("clickGuiKey") && co.get("clickGuiKey").isJsonPrimitive()) {
                ClientThemeManager.setClickGuiKey(co.get("clickGuiKey").getAsInt());
                syncClickGuiKeyToBindings(ClientThemeManager.getClickGuiKey());
            }
            if (co.has("floatingButtonEnabled") && co.get("floatingButtonEnabled").isJsonPrimitive()) {
                ClientThemeManager.setFloatingButtonEnabled(co.get("floatingButtonEnabled").getAsBoolean());
            }
            if (co.has("floatingButtonSize") && co.get("floatingButtonSize").isJsonPrimitive()) {
                ClientThemeManager.setFloatingButtonSize(co.get("floatingButtonSize").getAsFloat());
            }
            if (co.has("floatingBtnXRatio") && co.get("floatingBtnXRatio").isJsonPrimitive()
                    && co.has("floatingBtnYRatio") && co.get("floatingBtnYRatio").isJsonPrimitive()) {
                ClientThemeManager.setFloatingBtnPosRatio(
                        co.get("floatingBtnXRatio").getAsFloat(),
                        co.get("floatingBtnYRatio").getAsFloat()
                );
            }
            if (co.has("uiSoundsEnabled") && co.get("uiSoundsEnabled").isJsonPrimitive()) {
                ClientThemeManager.setUiSoundsEnabled(co.get("uiSoundsEnabled").getAsBoolean());
            }
            if (co.has("panicKey") && co.get("panicKey").isJsonPrimitive()) {
                CleanStateManager.setPanicKey(co.get("panicKey").getAsInt());
                bentoCachedPanicKey = Integer.MIN_VALUE;
            }
            if (co.has("restoreOnRePress") && co.get("restoreOnRePress").isJsonPrimitive()) {
                CleanStateManager.setRestoreOnRePress(co.get("restoreOnRePress").getAsBoolean());
            }
        }
        if (root.has("modules") && root.get("modules").isJsonObject()) {
            JsonObject modulesObj = root.getAsJsonObject("modules");
            for (CachedModuleRow row : allModuleRows) {
                if (row == null || row.module == null || row.name == null || !modulesObj.has(row.name)) {
                    continue;
                }
                JsonObject mObj = modulesObj.getAsJsonObject(row.name);
                Integer loadedKey = null;
                if (mObj.has("key") && mObj.get("key").isJsonPrimitive()) {
                    loadedKey = mObj.get("key").getAsInt();
                } else if (mObj.has("bind") && mObj.get("bind").isJsonPrimitive()) {
                    loadedKey = mObj.get("bind").getAsInt();
                } else if (mObj.has("keybind") && mObj.get("keybind").isJsonPrimitive()) {
                    loadedKey = mObj.get("keybind").getAsInt();
                }
                if ((loadedKey == null || loadedKey == -1 || loadedKey == 0)
                        && root.has("binds") && root.get("binds").isJsonObject()) {
                    JsonObject bindsObj = root.getAsJsonObject("binds");
                    if (bindsObj.has(row.name) && bindsObj.get(row.name).isJsonPrimitive()) {
                        loadedKey = bindsObj.get(row.name).getAsInt();
                    }
                }
                if (loadedKey != null) {
                    int k = loadedKey;
                    row.boundKey = (k == 0 || k == GLFW.GLFW_KEY_UNKNOWN) ? -1 : k;
                    PERSISTENT_MODULE_BINDS.put(row.name.toLowerCase(Locale.ROOT), row.boundKey);
                    if (isActionMacroRow(row)) {
                        invokeStaticMacroSetKey(row.module, row.boundKey);
                    }
                    setModuleBindKey(row.module, row.boundKey);
                    refreshModuleBindLabelIfNeeded(row, true);
                }
                if (mObj.has("expanded") && mObj.get("expanded").isJsonPrimitive()) {
                    row.expanded = mObj.get("expanded").getAsBoolean();
                }
                if (!isActionMacroRow(row) && mObj.has("enabled") && mObj.get("enabled").isJsonPrimitive()) {
                    boolean wantEnabled = mObj.get("enabled").getAsBoolean();
                    if ("Freelook".equalsIgnoreCase(row.name) && FreelookManager.isHoldMode()) {
                        wantEnabled = false;
                    }
                    try {
                        if (row.module.isEnabled() != wantEnabled) {
                            row.module.setEnabled(wantEnabled);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                if (mObj.has("settings") && mObj.get("settings").isJsonObject()) {
                    JsonObject settingsObj = mObj.getAsJsonObject("settings");
                    for (CachedSettingEntry se : row.settings) {
                        if (se == null || se.setting == null || se.name == null || !settingsObj.has(se.name)) {
                            continue;
                        }
                        JsonElement valEl = settingsObj.get(se.name);
                        try {
                            if (se.type == 0 && se.setting instanceof BooleanSetting bs && valEl.isJsonPrimitive()) {
                                bs.setValue(valEl.getAsBoolean());
                            } else if (se.type == 1 && se.setting instanceof NumberSetting ns && valEl.isJsonPrimitive()) {
                                ns.setValue(Mth.clamp(valEl.getAsDouble(), ns.getMin(), ns.getMax()));
                                updateCachedSliderStringIfNeeded(se);
                            } else if (se.type == 2 && se.setting instanceof ModeSetting ms && valEl.isJsonPrimitive()) {
                                String modeVal = valEl.getAsString();
                                if (ms.getModes() != null && ms.getModes().contains(modeVal)) {
                                    ms.setValue(modeVal);
                                }
                            } else if (se.type == 3 && se.setting instanceof MultiModeSetting mms && valEl.isJsonArray()) {
                                java.util.Set<String> wanted = new java.util.HashSet<>();
                                for (JsonElement e : valEl.getAsJsonArray()) {
                                    if (e.isJsonPrimitive()) {
                                        wanted.add(e.getAsString());
                                    }
                                }
                                for (String opt : se.modeOptions) {
                                    boolean cur = mms.isSelected(opt);
                                    boolean should = wanted.contains(opt);
                                    if (cur != should) {
                                        toggleMultiModeOption(mms, opt);
                                    }
                                }
                            } else if (se.type == 4 && se.setting instanceof StringSetting ss && valEl.isJsonPrimitive()) {
                                ss.setValue(valEl.getAsString());
                            } else if (se.type == 5 && se.setting instanceof RangeSetting rs) {
                                rs.fromJson(valEl);
                                updateCachedRangeStringIfNeeded(se);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    // Restore any extra/hidden settings from module.getSettings() (e.g., HUD xRatio/yRatio)
                    try {
                        List<Setting<?>> rawAll = row.module.getSettings();
                        if (rawAll != null) {
                            for (Setting<?> s : rawAll) {
                                if (s == null || s.getName() == null || !settingsObj.has(s.getName())) {
                                    continue;
                                }
                                try {
                                    JsonElement valEl = settingsObj.get(s.getName());
                                    if (s instanceof BooleanSetting bs && valEl.isJsonPrimitive()) {
                                        bs.setValue(valEl.getAsBoolean());
                                    } else if (s instanceof NumberSetting ns && valEl.isJsonPrimitive()) {
                                        ns.setValue(Mth.clamp(valEl.getAsDouble(), ns.getMin(), ns.getMax()));
                                    } else if (s instanceof ModeSetting ms && valEl.isJsonPrimitive()) {
                                        String mv = valEl.getAsString();
                                        if (ms.getModes() != null && ms.getModes().contains(mv)) {
                                            ms.setValue(mv);
                                        }
                                    } else if (s instanceof StringSetting ss && valEl.isJsonPrimitive()) {
                                        ss.setValue(valEl.getAsString());
                                    } else if (s instanceof RangeSetting rs) {
                                        rs.fromJson(valEl);
                                    }
                                } catch (Throwable settingErr) {
                                    RenderSafeGuard.onConfigSettingError(row.name, s.getName(), settingErr);
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        filterDirty = true;
        layoutDirty = true;
        return true;
    }

    private static void recordLastLoadedPointer(String profileName, Path slotPath) {
        try {
            Path defaultPath = getConfigFilePath();
            String slotFile = (slotPath != null && slotPath.getFileName() != null)
                    ? slotPath.getFileName().toString()
                    : CONFIG_SLOT_FILES[0];
            JsonObject defRoot = readJsonFileOrEmpty(defaultPath);
            defRoot.addProperty("lastActiveProfile", profileName != null && !profileName.isEmpty() ? profileName : "default");
            defRoot.addProperty("lastActiveSlotFile", slotFile);
            writeJsonFile(defaultPath, defRoot);
        } catch (Throwable ignored) {
        }
    }

    public boolean saveNamedConfig(String name) {
        return saveNamedConfig(name, true);
    }

    private boolean saveNamedConfig(String name, boolean notifyConfigManager) {
        if (allModuleRows == null || allModuleRows.length == 0) {
            return false;
        }
        String safe = sanitizeConfigName(name);
        if (safe.isEmpty()) {
            safe = "default";
        }
        try {
            activeConfigName = safe;
            Path targetPath = resolveSlotFilePath(safe);
            String slotFile = targetPath.getFileName().toString();
            JsonObject snapshot = serializeFullClientConfig();
            snapshot.addProperty("profileName", safe);
            snapshot.addProperty("slotFile", slotFile);
            snapshot.addProperty("lastActiveProfile", safe);
            snapshot.addProperty("lastActiveSlotFile", slotFile);
            writeJsonFile(targetPath, snapshot);
            if (!targetPath.equals(getConfigFilePath())) {
                recordLastLoadedPointer(safe, targetPath);
            }
            if (notifyConfigManager) {
                try {
                    attrium.ru.manager.Manager mgr = attrium.ru.manager.Manager.getInstance();
                    if (mgr != null && mgr.getConfigManager() != null) {
                        mgr.getConfigManager().markDirty();
                    }
                } catch (Throwable ignored) {
                }
            }
            refreshSavedConfigList(true);
            return true;
        } catch (Throwable ex) {
            return false;
        }
    }

    public boolean loadNamedConfig(String name) {
        String safe = sanitizeConfigName(name);
        if (safe.isEmpty()) {
            safe = "default";
        }
        try {
            Path targetPath = resolveSlotFilePath(safe);
            if (!Files.exists(targetPath)) {
                return false;
            }
            JsonObject targetObj = readJsonFileOrEmpty(targetPath);
            if (targetObj.size() == 0) {
                return false;
            }
            activeConfigName = safe;
            boolean ok = applyConfigJsonObject(targetObj);
            if (ok) {
                // Remember which config was last loaded so next launch autoloads it
                recordLastLoadedPointer(safe, targetPath);
            }
            return ok;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public void deleteNamedConfig(String name) {
        String safe = sanitizeConfigName(name);
        if (safe.isEmpty() || "default".equalsIgnoreCase(safe) || "acc".equalsIgnoreCase(safe)) {
            return;
        }
        try {
            Path targetPath = resolveSlotFilePath(safe);
            if (!targetPath.equals(getConfigFilePath())) {
                Files.deleteIfExists(targetPath);
            }
            if (safe.equalsIgnoreCase(activeConfigName)) {
                activeConfigName = "default";
                recordLastLoadedPointer("default", getConfigFilePath());
            }
            refreshSavedConfigList(true);
        } catch (Throwable ignored) {
        }
    }

    public static void trySaveConfigStatic() {
        GlassClickGuiScreen g = instance;
        if (g != null && g.allModuleRows != null && g.allModuleRows.length > 0) {
            String active = (g.activeConfigName != null && !g.activeConfigName.isEmpty()) ? g.activeConfigName : "default";
            g.saveNamedConfig(active, false);
        }
    }

    public boolean trySaveUnifiedConfigIfReady() {
        if (allModuleRows == null || allModuleRows.length == 0) {
            return false;
        }
        return saveNamedConfig(activeConfigName != null && !activeConfigName.isEmpty() ? activeConfigName : "default");
    }

    public void saveConfigNow() {
        saveNamedConfig(activeConfigName != null && !activeConfigName.isEmpty() ? activeConfigName : "default");
    }

    public void loadConfigIfPresent() {
        ensureShutdownHookRegistered();
        if (configLoadedOnce || allModuleRows == null || allModuleRows.length == 0) {
            return;
        }
        configLoadedOnce = true;
        try {
            Path defaultCfg = getConfigFilePath();
            JsonObject defaultRoot = readJsonFileOrEmpty(defaultCfg);
            if (defaultRoot.size() == 0) {
                JsonObject builtInDefault = decodeShareCode(DEFAULT_CONFIG_SHARE_CODE);
                if (builtInDefault == null || builtInDefault.size() == 0) {
                    return;
                }
                builtInDefault.addProperty("profileName", "default");
                builtInDefault.addProperty("slotFile", CONFIG_SLOT_FILES[0]);
                builtInDefault.addProperty("lastActiveProfile", "default");
                builtInDefault.addProperty("lastActiveSlotFile", CONFIG_SLOT_FILES[0]);
                activeConfigName = "default";
                applyConfigJsonObject(builtInDefault);
                activeConfigName = "default";
                writeJsonFile(defaultCfg, builtInDefault);
                refreshSavedConfigList(true);
                return;
            }

            // Check if a specific config slot (aav.json, aab.json, aan.json) was last loaded
            JsonObject toApply = defaultRoot;
            String rememberedName = "default";
            if (defaultRoot.has("lastActiveSlotFile") && defaultRoot.get("lastActiveSlotFile").isJsonPrimitive()) {
                String slotFile = defaultRoot.get("lastActiveSlotFile").getAsString();
                if (slotFile != null && !slotFile.isEmpty() && !"acc.json".equalsIgnoreCase(slotFile)) {
                    Path rememberedPath = getConfigDirPath().resolve(slotFile);
                    if (Files.exists(rememberedPath)) {
                        JsonObject slotObj = readJsonFileOrEmpty(rememberedPath);
                        if (slotObj.size() > 0) {
                            toApply = slotObj;
                            if (slotObj.has("profileName") && slotObj.get("profileName").isJsonPrimitive()) {
                                rememberedName = sanitizeConfigName(slotObj.get("profileName").getAsString());
                            } else if (defaultRoot.has("lastActiveProfile") && defaultRoot.get("lastActiveProfile").isJsonPrimitive()) {
                                rememberedName = sanitizeConfigName(defaultRoot.get("lastActiveProfile").getAsString());
                            } else {
                                rememberedName = slotFile.replace(".json", "");
                            }
                        }
                    }
                }
            }
            if (rememberedName == null || rememberedName.isEmpty()) {
                rememberedName = "default";
            }
            activeConfigName = rememberedName;
            applyConfigJsonObject(toApply);
            activeConfigName = rememberedName;
            refreshSavedConfigList(true);
        } catch (Throwable ex) {
            {}
            {}
        }
    }

    // =========================================================================
    // Dedicated ClickGUI HUD Tab (activeTopTabIndex == 2) — Polished Glass Cards
    // =========================================================================
    private void ensureHudTabComponents() {
        if (hudHeaderTitleComp != null) return;
        hudHeaderTitleComp = Component.literal("HUD Widgets").withStyle(HudManager.getBoldStyle());
        hudEditLayoutComp = Component.literal("Edit Layout").withStyle(HudManager.getBoldStyle());
        hudResetAllComp = Component.literal("Reset").withStyle(nunitoRegularStyle);
        hudMovePillComp = Component.literal("Move").withStyle(nunitoRegularStyle);
    }

    private float computeHudCardProgress(int index) {
        float t = Mth.clamp((hudTabOpenTime - index * 0.032F) / 0.20F, 0.0F, 1.0F);
        float inv = 1.0F - t;
        return 1.0F - inv * inv * inv; // easeOutCubic
    }

    private void enqueueHudTopBar(int mouseX, int mouseY) {
        ensureHudTabComponents();
        int accent = ClientThemeManager.getAccentArgb();
        int barY = searchBoxY;
        int barH = searchBoxH;

        int activeCount = 0;
        int totalCount = 0;
        if (allModuleRows != null) {
            for (CachedModuleRow row : allModuleRows) {
                if (row != null && row.module instanceof HudModule) {
                    totalCount++;
                    if (row.module.isEnabled()) activeCount++;
                }
            }
        }
        if (activeCount != hudCachedActiveCount || totalCount != hudCachedTotalCount || hudCountPillComp == null) {
            hudCachedActiveCount = activeCount;
            hudCachedTotalCount = totalCount;
            hudCountPillComp = Component.literal(activeCount + " / " + totalCount + " Active").withStyle(nunitoRegularStyle);
        }

        enqueueComponentText(hudHeaderTitleComp, listLeft + 4, barY + 6, COLOR_TEXT_BRIGHT_WHITE);
        int titleW = this.font.width(hudHeaderTitleComp);
        int pillW = this.font.width(hudCountPillComp) + 12;
        int pillX = listLeft + 4 + titleW + 8;
        drawRoundedRect(pillX, barY + 3, pillW, barH - 6, 6, ClientThemeManager.getAccentWithAlpha(0.18F));
        enqueueComponentText(hudCountPillComp, pillX + 6, barY + 6, accent);

        // Right-aligned "Edit Layout" (accent) + "Reset" (glass) pills
        hudEditLayoutBtnW = 82;
        hudEditLayoutBtnH = barH;
        hudEditLayoutBtnX = listRight - hudEditLayoutBtnW;
        hudEditLayoutBtnY = barY;

        hudResetBtnW = 48;
        hudResetBtnH = barH;
        hudResetBtnX = hudEditLayoutBtnX - hudResetBtnW - 6;
        hudResetBtnY = barY;

        boolean hoverReset = isHovered(mouseX, mouseY, hudResetBtnX, hudResetBtnY, hudResetBtnW, hudResetBtnH);
        drawRoundedRect(hudResetBtnX, hudResetBtnY, hudResetBtnW, hudResetBtnH, 7,
                hoverReset ? 0x36FFFFFF : 0x1EFFFFFF);
        int rw = this.font.width(hudResetAllComp);
        enqueueComponentText(hudResetAllComp, hudResetBtnX + (hudResetBtnW - rw) / 2,
                hudResetBtnY + 6, hoverReset ? COLOR_TEXT_BRIGHT_WHITE : 0xFFD1D5DB);

        boolean hoverEdit = isHovered(mouseX, mouseY, hudEditLayoutBtnX, hudEditLayoutBtnY, hudEditLayoutBtnW, hudEditLayoutBtnH);
        int editBg = hoverEdit ? lerpColor(accent, 0xFFFFFFFF, 0.16F) : accent;
        drawRoundedRect(hudEditLayoutBtnX, hudEditLayoutBtnY, hudEditLayoutBtnW, hudEditLayoutBtnH, 7, editBg);
        int lw = this.font.width(hudEditLayoutComp);
        enqueueComponentText(hudEditLayoutComp, hudEditLayoutBtnX + (hudEditLayoutBtnW - lw) / 2,
                hudEditLayoutBtnY + 6, 0xFF0B0D10);
    }

    private void renderHudTabPanel(GuiGraphics guiGraphics, float dt, int mouseX, int mouseY) {
        ensureHudTabComponents();
        int accent = ClientThemeManager.getAccentArgb();
        int cardGap = 8;
        int headerH = ROW_HEIGHT + 2;
        boolean mouseInsideViewport = isHovered(mouseX, mouseY, listLeft, listTop, listRight - listLeft, listHeight);

        float totalH = 6.0F;
        for (CachedModuleRow row : allModuleRows) {
            if (row == null || !(row.module instanceof HudModule)) continue;
            row.toggleAnim = AnimationUtil.lerp(row.toggleAnim, row.module.isEnabled() ? 1.0F : 0.0F, 15.0F, dt);
            row.expandAnim = AnimationUtil.lerp(row.expandAnim, row.expanded ? 1.0F : 0.0F, 13.0F, dt);
            int visibleSettings = 0;
            for (CachedSettingEntry se : row.settings) {
                if (se != null && se.visible) visibleSettings++;
            }
            row.cachedVisibleSettingCount = visibleSettings;
            int drawerTargetH = computeFullDrawerHeightForRow(row, Math.max(120, rowWidth - 12));
            int curDrawerH = Math.round(drawerTargetH * row.expandAnim);
            row.cachedTotalHeight = headerH + curDrawerH;
            totalH += row.cachedTotalHeight + cardGap;
        }

        hudMaxScrollOffset = Math.max(0.0F, totalH - listHeight + 8.0F);
        hudTargetScrollOffset = Mth.clamp(hudTargetScrollOffset, 0.0F, hudMaxScrollOffset);
        hudScrollOffset = AnimationUtil.lerp(hudScrollOffset, hudTargetScrollOffset, 16.0F, dt);

        int cursorY = listTop + 4 - Math.round(hudScrollOffset);
        int cardIdx = 0;
        for (CachedModuleRow row : allModuleRows) {
            if (row == null || !(row.module instanceof HudModule hudMod)) continue;
            int cardH = row.cachedTotalHeight;
            float prog = computeHudCardProgress(cardIdx++);
            int drawY = cursorY + Math.round(10.0F * (1.0F - prog));

            if (drawY + cardH >= listTop - 12 && drawY <= listBottom + 12 && prog > 0.04F) {
                boolean hoveredCard = mouseInsideViewport && isHovered(mouseX, mouseY, listLeft, drawY, rowWidth, headerH);
                row.hoverAnim = AnimationUtil.lerp(row.hoverAnim, hoveredCard ? 1.0F : 0.0F, 14.0F, dt);

                // Smooth hover-elevated glass card (11px radius, live panel opacity)
                int baseCardCol = lerpColor(0xB813161F, 0xD81B202E, row.hoverAnim);
                int cardCol = multiplyAlpha(baseCardCol, prog);
                HudManager.drawGlassCard(guiGraphics, listLeft, drawY, rowWidth, cardH, 11, baseCardCol, prog);

                // Subtle left 3px animated active indicator pill
                if (row.toggleAnim > 0.03F) {
                    int pillH = Math.max(8, Math.round((headerH - 16) * row.toggleAnim));
                    int pillY = drawY + (headerH - pillH) / 2;
                    HudManager.drawRoundedRect(guiGraphics, listLeft + 2, pillY, 3, pillH, 1,
                            multiplyAlpha(accent, row.toggleAnim * prog));
                }

                // Soft 28x28 rounded icon badge with animated accent blend
                int iconSize = 28;
                int iconX = listLeft + 11;
                int iconY = drawY + (headerH - iconSize) / 2;
                int iconBg = lerpColor(0x1EFFFFFF, ClientThemeManager.getAccentWithAlpha(0.22F), row.toggleAnim);
                HudManager.drawRoundedRect(guiGraphics, iconX, iconY, iconSize, iconSize, 8, multiplyAlpha(iconBg, prog));
                Component iconComp = Component.literal(hudMod.getIconGlyph()).withStyle(HudManager.getBoldStyle());
                int icW = this.font.width(iconComp);
                int iconFg = multiplyAlpha(lerpColor(0xFF94A3B8, accent, row.toggleAnim), prog);
                if ((iconFg >>> 24) > 8) {
                    guiGraphics.drawString(this.font, iconComp, iconX + (iconSize - icW) / 2, iconY + 10, iconFg, false);
                }

                // Title & Description (crisp white when ON, muted slate when OFF)
                int textX = iconX + iconSize + 10;
                int titleCol = multiplyAlpha(lerpColor(0xFFCBD5E1, 0xFFFFFFFF, row.toggleAnim), prog);
                int descCol = multiplyAlpha(0xFF8B93A6, prog);
                if ((titleCol >>> 24) > 8) {
                    guiGraphics.drawString(this.font, row.nunitoTitle, textX, drawY + 10, titleCol, false);
                    guiGraphics.drawString(this.font, row.nunitoRegularDesc, textX, drawY + 24, descCol, false);
                }

                // Right-side Elastic iOS Pill Toggle (stretches mid-slide, live accent)
                int toggleW = 28;
                int toggleH = 15;
                int toggleX = listLeft + rowWidth - 12 - toggleW;
                int toggleY = drawY + (headerH - toggleH) / 2;
                drawElasticPillImmediate(guiGraphics, toggleX, toggleY, toggleW, toggleH, row.toggleAnim, prog);

                // Expand Chevron
                int chevX = toggleX - 15;
                int chevY = drawY + (headerH - 8) / 2;
                int chevCol = multiplyAlpha(row.expanded ? accent : 0xFF8B93A6, prog);
                if ((chevCol >>> 24) > 8) {
                    guiGraphics.drawString(this.font,
                            row.expanded ? chevronExpandedComponent : chevronCollapsedComponent,
                            chevX, chevY, chevCol, false);
                }

                // Sleek "Move" Pill Button
                int editW = 44;
                int editH = 18;
                int editX = chevX - editW - 8;
                int editY = drawY + (headerH - editH) / 2;
                boolean hoverEdit = mouseInsideViewport && isHovered(mouseX, mouseY, editX, editY, editW, editH);
                int editPillBg = hoverEdit ? ClientThemeManager.getAccentWithAlpha(0.28F * prog) : multiplyAlpha(0x1CFFFFFF, prog);
                HudManager.drawRoundedRect(guiGraphics, editX, editY, editW, editH, 6, editPillBg);
                int ew = this.font.width(hudMovePillComp);
                int editFg = multiplyAlpha(hoverEdit ? accent : 0xFFD1D5DB, prog);
                if ((editFg >>> 24) > 8) {
                    guiGraphics.drawString(this.font, hudMovePillComp, editX + (editW - ew) / 2, editY + 5, editFg, false);
                }

                // Smoothly expanded inline settings drawer with subtle top divider
                if (row.expandAnim > 0.05F && row.cachedVisibleSettingCount > 0) {
                    guiGraphics.fill(listLeft + 12, drawY + headerH, listLeft + rowWidth - 12, drawY + headerH + 1,
                            multiplyAlpha(0x1CFFFFFF, row.expandAnim * prog));
                    resetBatchQueues();
                    enqueueModuleSettingsDrawer(row, listLeft + 6, drawY + headerH + 2, rowWidth - 12,
                            mouseX, mouseY, mouseInsideViewport);
                    flushBatchedRenderPasses(guiGraphics);
                }
            }

            cursorY += cardH + cardGap;
        }
    }

    private void handleHudTabClick(int mouseX, int mouseY, boolean leftClicked, boolean rightClicked) {
        if (!leftClicked && !rightClicked) return;

        if (leftClicked && isHovered(mouseX, mouseY, hudEditLayoutBtnX, hudEditLayoutBtnY, hudEditLayoutBtnW, hudEditLayoutBtnH)) {
            HudManager.setLayoutEditorActive(true, null);
            SoundUtil.playClick();
            return;
        }
        if (leftClicked && isHovered(mouseX, mouseY, hudResetBtnX, hudResetBtnY, hudResetBtnW, hudResetBtnH)) {
            ClientThemeManager.resetLayout();
            saveConfigNow();
            SoundUtil.playTogglePop(true);
            return;
        }
        if (!isHovered(mouseX, mouseY, listLeft, listTop, listRight - listLeft, listHeight)) {
            return;
        }

        int cardGap = 8;
        int headerH = ROW_HEIGHT + 2;
        int cursorY = listTop + 4 - Math.round(hudScrollOffset);

        for (CachedModuleRow row : allModuleRows) {
            if (row == null || !(row.module instanceof HudModule hudMod)) continue;
            int cardH = row.cachedTotalHeight;

            if (isHovered(mouseX, mouseY, listLeft, cursorY, rowWidth, cardH)) {
                int toggleW = 28;
                int toggleH = 15;
                int toggleX = listLeft + rowWidth - 12 - toggleW;
                int toggleY = cursorY + (headerH - toggleH) / 2;

                int chevX = toggleX - 15;
                int editW = 44;
                int editH = 18;
                int editX = chevX - editW - 8;
                int editY = cursorY + (headerH - editH) / 2;

                // Elastic Pill Toggle or Right-Click Header -> mutates exact same Module#toggle()
                if (isHovered(mouseX, mouseY, toggleX - 4, toggleY - 4, toggleW + 8, toggleH + 8)
                        || (rightClicked && isHovered(mouseX, mouseY, listLeft, cursorY, rowWidth, headerH))) {
                    row.module.toggle();
                    SoundUtil.playTogglePop(row.module.isEnabled());
                    saveConfigNow();
                    return;
                }

                // "Move" Pill -> enters Layout Editor focused on this HudModule
                if (leftClicked && isHovered(mouseX, mouseY, editX, editY, editW, editH)) {
                    if (!hudMod.isEnabled()) {
                        hudMod.setEnabled(true);
                    }
                    HudManager.setLayoutEditorActive(true, hudMod);
                    SoundUtil.playClick();
                    return;
                }

                // Header Left-Click -> expands/collapses all HudModule settings inline
                if (leftClicked && isHovered(mouseX, mouseY, listLeft, cursorY, rowWidth, headerH)) {
                    if (row.settings.length > 0) {
                        row.expanded = !row.expanded;
                        layoutDirty = true;
                        SoundUtil.playClick();
                    }
                    return;
                }

                // Inline Settings Drawer Clicks (ModeSetting, NumberSetting, BooleanSetting)
                if (row.expanded && isHovered(mouseX, mouseY, listLeft, cursorY + headerH, rowWidth, cardH - headerH)) {
                    int drawerX = listLeft + 4;
                    int drawerW = rowWidth - 8;
                    int curY = cursorY + headerH + 5;
                    for (int s = 0; s < row.settings.length; s++) {
                        CachedSettingEntry se = row.settings[s];
                        if (se == null || !se.visible) continue;
                        int rowH = computeSettingRowHeight(se, drawerW);
                        if (isHovered(mouseX, mouseY, drawerX, curY, drawerW, rowH)) {
                            handleSettingRowClick(se, drawerX, curY, drawerW, mouseX, mouseY, leftClicked);
                            layoutDirty = true;
                            saveConfigNow();
                            return;
                        }
                        curY += rowH;
                    }
                }
                return;
            }
            cursorY += cardH + cardGap;
        }
    }

    // =========================================================================
    // Bento-Style 3-Card Client Tab (Appearance & Theme Engine + Controls & Mobile)
    // =========================================================================
    private void ensureBentoComponents() {
        if (bentoBrandComp != null) return;
        bentoBrandComp = Component.literal("Attrium").withStyle(HudManager.getBoldStyle());
        bentoVerComp = Component.literal("1.21.11").withStyle(HudManager.getBoldStyle());
        bentoOpenFolderComp = Component.literal("Open Folder").withStyle(nunitoRegularStyle);
        bentoResetLayoutComp = Component.literal("Reset Layout").withStyle(nunitoRegularStyle);
        bentoAppearanceTitleComp = Component.literal("Appearance").withStyle(HudManager.getBoldStyle());
        bentoAccentLabelComp = Component.literal("Accent Theme").withStyle(nunitoRegularStyle);
        bentoOpacityLabelComp = Component.literal("Glass Opacity").withStyle(nunitoRegularStyle);
        bentoBgDimLabelComp = Component.literal("Background Dim").withStyle(nunitoRegularStyle);
        bentoControlsTitleComp = Component.literal("Controls & Mobile").withStyle(HudManager.getBoldStyle());
        bentoScaleLabelComp = Component.literal("GUI Scale").withStyle(nunitoRegularStyle);
        for (int i = 0; i < 4; i++) {
            bentoScaleOptComps[i] = Component.literal(ClientThemeManager.GUI_SCALE_LABELS[i]).withStyle(nunitoRegularStyle);
        }
        bentoKeybindLabelComp = Component.literal("ClickGUI Keybind").withStyle(nunitoRegularStyle);
        bentoGuiKeyListenComp = Component.literal("[ ... ]").withStyle(HudManager.getBoldStyle());
        bentoFloatingLabelComp = Component.literal("Floating Touch Button").withStyle(nunitoRegularStyle);
        bentoSoundsLabelComp = Component.literal("UI Feedback Sounds").withStyle(nunitoRegularStyle);
        bentoCleanStateComp = Component.literal("Clean State").withStyle(HudManager.getBoldStyle());
        bentoPanicKeyLabelComp = Component.literal("Panic Key").withStyle(nunitoRegularStyle);
        bentoRestoreLabelComp = Component.literal("Restore on Re-Press").withStyle(nunitoRegularStyle);
    }

    private void stepClientBentoAnimations(float dt) {
        float rate = 1.0F - (float) Math.exp(-14.0F * dt);
        int activeAccent = ClientThemeManager.getAccentIndex();
        for (int i = 0; i < 4; i++) {
            float target = (i == activeAccent) ? 1.0F : 0.0F;
            swatchRingAnim[i] += (target - swatchRingAnim[i]) * rate;
        }
        bgDimToggleAnim += ((ClientThemeManager.isBackgroundDimEnabled() ? 1.0F : 0.0F) - bgDimToggleAnim) * rate;
        floatingBtnToggleAnim += ((ClientThemeManager.isFloatingButtonEnabled() ? 1.0F : 0.0F) - floatingBtnToggleAnim) * rate;
        uiSoundsToggleAnim += ((ClientThemeManager.isUiSoundsEnabled() ? 1.0F : 0.0F) - uiSoundsToggleAnim) * rate;
        restoreRePressToggleAnim += ((CleanStateManager.isRestoreOnRePress() ? 1.0F : 0.0F) - restoreRePressToggleAnim) * rate;
    }

    private float computeBentoCardProgress(int cardIndex) {
        float t = Mth.clamp((clientTabOpenTime - cardIndex * 0.035F) / 0.22F, 0.0F, 1.0F);
        float inv = 1.0F - t;
        return 1.0F - inv * inv * inv; // easeOutCubic
    }

    private void renderClientBentoDashboard(GuiGraphics guiGraphics, float dt, int mouseX, int mouseY, int bentoTop) {
        ensureBentoComponents();
        Minecraft mc = Minecraft.getInstance();
        int accent = ClientThemeManager.getAccentArgb();

        int gap = 10;
        int fullW = rowWidth;
        int bannerH = 54;
        int bottomYBase = bentoTop + bannerH + gap;
        int bottomH = Math.max(165, listBottom - bottomYBase - 4);
        int leftCardW = (fullW - gap) / 2;
        int rightCardW = fullW - gap - leftCardW;
        int leftCardX = listLeft;
        int rightCardX = leftCardX + leftCardW + gap;

        // ---------------------------------------------------------------------
        // Card 0: Top Profile Banner (Full Width, 54px height, 12px radius)
        // ---------------------------------------------------------------------
        float p0 = computeBentoCardProgress(0);
        int y0 = bentoTop + Math.round(12.0F * (1.0F - p0));
        int bg0 = ClientThemeManager.getBentoCardBgColor(p0);
        HudManager.drawGlassCard(guiGraphics, leftCardX, y0, fullW, bannerH, 12, ClientThemeManager.getBentoCardBgColor(1.0F), p0);

        if (p0 > 0.05F) {
            // Left: 34x34 rounded player avatar + 7px glowing online status dot
            int avSize = 34;
            int avX = leftCardX + 12;
            int avY = y0 + (bannerH - avSize) / 2;
            HudManager.drawRoundedRect(guiGraphics, avX - 1, avY - 1, avSize + 2, avSize + 2, 8,
                    ClientThemeManager.getAccentWithAlpha(0.28F * p0));
            if (mc != null && mc.player != null) {
                HudManager.drawPlayerAvatar(guiGraphics, mc, mc.player, avX, avY, avSize);
            } else {
                HudManager.drawRoundedRect(guiGraphics, avX, avY, avSize, avSize, 7, 0xFF1F2937);
            }
            // Live glowing 7px online status dot tucked into bottom-right corner
            HudManager.drawRoundedRect(guiGraphics, avX + avSize - 6, avY + avSize - 6, 9, 9, 4,
                    ClientThemeManager.getAccentWithAlpha(0.35F * p0));
            HudManager.drawRoundedRect(guiGraphics, avX + avSize - 5, avY + avSize - 5, 7, 7, 3,
                    multiplyAlpha(accent, p0));

            // Center: "Attrium" Bold + "1.21.11" cyan pill + "Active Config: <name>"
            int tx = avX + avSize + 12;
            int whiteCol = multiplyAlpha(0xFFFFFFFF, p0);
            int mutedCol = multiplyAlpha(0xFF9CA3AF, p0);
            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoBrandComp, tx, y0 + 13, whiteCol, false);
                int brandW = this.font.width(bentoBrandComp);
                int verW = this.font.width(bentoVerComp) + 10;
                int verX = tx + brandW + 7;
                HudManager.drawRoundedRect(guiGraphics, verX, y0 + 11, verW, 13, 5,
                        ClientThemeManager.getAccentWithAlpha(0.22F * p0));
                guiGraphics.drawString(this.font, bentoVerComp, verX + 5, y0 + 13, multiplyAlpha(accent, p0), false);

                String cfgLabel = "Active Config: " + (activeConfigName != null ? activeConfigName : "Default");
                if (!cfgLabel.equals(bentoCachedConfigStr) || bentoActiveCfgComp == null) {
                    bentoCachedConfigStr = cfgLabel;
                    bentoActiveCfgComp = Component.literal(cfgLabel).withStyle(nunitoRegularStyle);
                }
                guiGraphics.drawString(this.font, bentoActiveCfgComp, tx, y0 + 30, mutedCol, false);
            }

            // Right: Two 26px-tall, 8px-radius pill buttons ("Open Folder", "Reset Layout")
            int btnH = 26;
            int btnY = y0 + (bannerH - btnH) / 2;
            int resetW = 74;
            int folderW = 72;
            int resetX = leftCardX + fullW - resetW - 10;
            int folderX = resetX - folderW - 6;

            boolean hoverFolder = isHovered(mouseX, mouseY, folderX, btnY, folderW, btnH);
            boolean hoverReset = isHovered(mouseX, mouseY, resetX, btnY, resetW, btnH);

            HudManager.drawRoundedRect(guiGraphics, folderX, btnY, folderW, btnH, 8,
                    multiplyAlpha(hoverFolder ? 0x38FFFFFF : 0x20FFFFFF, p0));
            int fw = this.font.width(bentoOpenFolderComp);
            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoOpenFolderComp, folderX + (folderW - fw) / 2, btnY + 9, whiteCol, false);
            }

            HudManager.drawRoundedRect(guiGraphics, resetX, btnY, resetW, btnH, 8,
                    ClientThemeManager.getAccentWithAlpha((hoverReset ? 0.34F : 0.20F) * p0));
            int rw = this.font.width(bentoResetLayoutComp);
            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoResetLayoutComp, resetX + (resetW - rw) / 2, btnY + 9, multiplyAlpha(accent, p0), false);
            }
        }

        // ---------------------------------------------------------------------
        // Card 1: Bottom-Left — Appearance & Theme Engine (12px radius)
        // ---------------------------------------------------------------------
        float p1 = computeBentoCardProgress(1);
        int y1 = bottomYBase + Math.round(12.0F * (1.0F - p1));
        HudManager.drawGlassCard(guiGraphics, leftCardX, y1, leftCardW, bottomH, 12,
                ClientThemeManager.getBentoCardBgColor(1.0F), p1);

        if (p1 > 0.05F) {
            int pad = 14;
            int cx = leftCardX + pad;
            int innerW = leftCardW - pad * 2;
            int whiteCol = multiplyAlpha(0xFFFFFFFF, p1);
            int mutedCol = multiplyAlpha(0xFF9CA3AF, p1);

            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoAppearanceTitleComp, cx, y1 + 13, whiteCol, false);
                guiGraphics.drawString(this.font, bentoAccentLabelComp, cx, y1 + 34, mutedCol, false);
            }

            // 4 Circular 22px Accent Swatch Orbs with animated outer selection ring
            int orbSize = 22;
            int orbY = y1 + 50;
            int orbStride = 34;
            for (int i = 0; i < 4; i++) {
                int ox = cx + i * orbStride;
                int swatchCol = ClientThemeManager.ACCENT_SWATCHES[i];
                float ringA = swatchRingAnim[i];
                if (ringA > 0.02F) {
                    int exp = Math.round(3.0F * ringA);
                    int ringCol = (Mth.clamp(Math.round(ringA * p1 * 180.0F), 0, 180) << 24) | (swatchCol & 0x00FFFFFF);
                    HudManager.drawRoundedRect(guiGraphics, ox - exp, orbY - exp, orbSize + exp * 2, orbSize + exp * 2, (orbSize + exp * 2) / 2, ringCol);
                }
                HudManager.drawRoundedRect(guiGraphics, ox, orbY, orbSize, orbSize, orbSize / 2, multiplyAlpha(swatchCol, p1));
            }

            // Panel Opacity Slider (55% - 95%, rounded 6px track with glowing accent thumb)
            int opLabelY = y1 + 88;
            int opPct = Math.round(ClientThemeManager.getPanelOpacity() * 100.0F);
            if (opPct != bentoCachedOpacityPct || bentoOpacityValComp == null) {
                bentoCachedOpacityPct = opPct;
                bentoOpacityValComp = Component.literal(opPct + "%").withStyle(nunitoRegularStyle);
            }
            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoOpacityLabelComp, cx, opLabelY, mutedCol, false);
                int vw = this.font.width(bentoOpacityValComp);
                guiGraphics.drawString(this.font, bentoOpacityValComp, cx + innerW - vw, opLabelY, multiplyAlpha(accent, p1), false);
            }

            int trackY = opLabelY + 15;
            int trackH = 6;
            clientOpacitySliderX = cx;
            clientOpacitySliderW = innerW;
            float opRatio = Mth.clamp((ClientThemeManager.getPanelOpacity() - 0.55F) / 0.40F, 0.0F, 1.0F);
            HudManager.drawRoundedRect(guiGraphics, cx, trackY, innerW, trackH, 3, multiplyAlpha(0xFF232735, p1));
            int fillW = Math.max(6, Math.round(innerW * opRatio));
            HudManager.drawRoundedRect(guiGraphics, cx, trackY, fillW, trackH, 3, multiplyAlpha(accent, p1));
            int thumbX = cx + fillW - 5;
            HudManager.drawRoundedRect(guiGraphics, thumbX - 1, trackY - 3, 12, 12, 6, ClientThemeManager.getAccentWithAlpha(0.35F * p1));
            HudManager.drawRoundedRect(guiGraphics, thumbX, trackY - 2, 10, 10, 5, multiplyAlpha(0xFFFFFFFF, p1));

            // Background Dim Toggle
            int dimY = y1 + 128;
            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoBgDimLabelComp, cx, dimY + 2, whiteCol, false);
            }
            drawElasticPillImmediate(guiGraphics, cx + innerW - 26, dimY, 26, 14, bgDimToggleAnim, p1);
        }

        // ---------------------------------------------------------------------
        // Card 2: Bottom-Right — Controls & Mobile Experience (12px radius)
        // ---------------------------------------------------------------------
        float p2 = computeBentoCardProgress(2);
        int y2 = bottomYBase + Math.round(12.0F * (1.0F - p2));
        HudManager.drawGlassCard(guiGraphics, rightCardX, y2, rightCardW, bottomH, 12,
                ClientThemeManager.getBentoCardBgColor(1.0F), p2);

        if (p2 > 0.05F) {
            int pad = 14;
            int cx = rightCardX + pad;
            int innerW = rightCardW - pad * 2;
            int whiteCol = multiplyAlpha(0xFFFFFFFF, p2);
            int mutedCol = multiplyAlpha(0xFF9CA3AF, p2);

            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoControlsTitleComp, cx, y2 + 13, whiteCol, false);
                guiGraphics.drawString(this.font, bentoScaleLabelComp, cx, y2 + 32, mutedCol, false);
            }

            // Segmented GUI Scale Pill Bar (0.85x | 1.0x | 1.15x | 1.30x) with sliding highlight
            int segY = y2 + 45;
            int segH = 20;
            HudManager.drawRoundedRect(guiGraphics, cx, segY, innerW, segH, 7, multiplyAlpha(0xFF1A1E2A, p2));
            int segW = innerW / 4;
            int activeScaleIdx = ClientThemeManager.getGuiScaleIndex();
            float targetSegX = cx + activeScaleIdx * segW + 2;
            float targetSegW = segW - 4;
            float slideFactor = 1.0F - (float) Math.exp(-16.0F * dt);
            if (guiScalePillX < 0.0F) {
                guiScalePillX = targetSegX;
                guiScalePillW = targetSegW;
            } else {
                guiScalePillX += (targetSegX - guiScalePillX) * slideFactor;
                guiScalePillW += (targetSegW - guiScalePillW) * slideFactor;
            }
            HudManager.drawRoundedRect(guiGraphics, Math.round(guiScalePillX), segY + 2, Math.round(guiScalePillW), segH - 4, 5,
                    multiplyAlpha(accent, p2));
            for (int i = 0; i < 4; i++) {
                int sx = cx + i * segW;
                int lw = this.font.width(bentoScaleOptComps[i]);
                int tc = (i == activeScaleIdx) ? multiplyAlpha(0xFF0B0D10, p2) : mutedCol;
                if ((tc >>> 24) > 8) {
                    guiGraphics.drawString(this.font, bentoScaleOptComps[i], sx + (segW - lw) / 2, segY + 6, tc, false);
                }
            }

            // ClickGUI Keybind Pill ([ RSHIFT ])
            int kbY = y2 + 72;
            int guiKey = ClientThemeManager.getClickGuiKey();
            if (guiKey != bentoCachedGuiKey || bentoGuiKeyValComp == null) {
                bentoCachedGuiKey = guiKey;
                bentoGuiKeyValComp = Component.literal("[ " + formatBoundKeyDisplayName(guiKey) + " ]").withStyle(HudManager.getBoldStyle());
            }
            Component kbComp = listeningForGuiKeybind ? bentoGuiKeyListenComp : bentoGuiKeyValComp;
            int kbPillW = Math.max(52, this.font.width(kbComp) + 12);
            int kbPillX = cx + innerW - kbPillW;
            float pulse = listeningForGuiKeybind ? (0.35F + 0.30F * (float) Math.sin(System.currentTimeMillis() * 0.008D)) : 0.16F;
            HudManager.drawRoundedRect(guiGraphics, kbPillX, kbY - 2, kbPillW, 16, 6,
                    ClientThemeManager.getAccentWithAlpha(pulse * p2));
            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoKeybindLabelComp, cx, kbY + 2, whiteCol, false);
                int kw = this.font.width(kbComp);
                guiGraphics.drawString(this.font, kbComp, kbPillX + (kbPillW - kw) / 2, kbY + 2,
                        multiplyAlpha(listeningForGuiKeybind ? accent : 0xFFFFFFFF, p2), false);
            }

            // Panic Key Pill ([ NONE ] / [ END ]) with coral-red pulse when listening
            int pkY = y2 + 94;
            int pKey = CleanStateManager.getPanicKey();
            if (pKey != bentoCachedPanicKey || bentoPanicKeyValComp == null) {
                bentoCachedPanicKey = pKey;
                String pkStr = pKey > 0 ? formatBoundKeyDisplayName(pKey) : "NONE";
                bentoPanicKeyValComp = Component.literal("[ " + pkStr + " ]").withStyle(HudManager.getBoldStyle());
            }
            Component pkComp = listeningForPanicKeybind ? bentoGuiKeyListenComp : bentoPanicKeyValComp;
            int pkPillW = Math.max(52, this.font.width(pkComp) + 12);
            int pkPillX = cx + innerW - pkPillW;
            int pkBg = listeningForPanicKeybind
                    ? multiplyAlpha(0x55EF4444, p2)
                    : multiplyAlpha(0x28EF4444, p2);
            HudManager.drawRoundedRect(guiGraphics, pkPillX, pkY - 2, pkPillW, 16, 6, pkBg);
            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoPanicKeyLabelComp, cx, pkY + 2, whiteCol, false);
                int pkw = this.font.width(pkComp);
                guiGraphics.drawString(this.font, pkComp, pkPillX + (pkPillW - pkw) / 2, pkY + 2,
                        multiplyAlpha(listeningForPanicKeybind ? 0xFFFF6B6B : 0xFFEF4444, p2), false);
            }

            // Restore on Re-Press Toggle
            int rstY = y2 + 115;
            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoRestoreLabelComp, cx, rstY + 2, whiteCol, false);
            }
            drawElasticPillImmediate(guiGraphics, cx + innerW - 26, rstY, 26, 13, restoreRePressToggleAnim, p2);

            // Floating Touch Button Toggle + Compact Size Slider
            int flY = y2 + 133;
            if ((whiteCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoFloatingLabelComp, cx, flY + 2, whiteCol, false);
            }
            drawElasticPillImmediate(guiGraphics, cx + innerW - 26, flY, 26, 13, floatingBtnToggleAnim, p2);

            int flSizeY = y2 + 149;
            int flSizeInt = Math.round(ClientThemeManager.getFloatingButtonSize());
            if (flSizeInt != bentoCachedFloatSize || bentoFloatSizeValComp == null) {
                bentoCachedFloatSize = flSizeInt;
                bentoFloatSizeValComp = Component.literal(flSizeInt + "px").withStyle(nunitoRegularStyle);
            }
            int flValW = this.font.width(bentoFloatSizeValComp);
            int flTrackW = Math.max(40, innerW - flValW - 10);
            clientFloatSizeSliderX = cx;
            clientFloatSizeSliderW = flTrackW;
            float flRatio = Mth.clamp((ClientThemeManager.getFloatingButtonSize() - 20.0F) / 16.0F, 0.0F, 1.0F);
            HudManager.drawRoundedRect(guiGraphics, cx, flSizeY + 2, flTrackW, 4, 2, multiplyAlpha(0xFF232735, p2));
            int flFillW = Math.max(5, Math.round(flTrackW * flRatio));
            HudManager.drawRoundedRect(guiGraphics, cx, flSizeY + 2, flFillW, 4, 2, multiplyAlpha(accent, p2));
            HudManager.drawRoundedRect(guiGraphics, cx + flFillW - 4, flSizeY, 8, 8, 4, multiplyAlpha(0xFFFFFFFF, p2));
            if ((mutedCol >>> 24) > 8) {
                guiGraphics.drawString(this.font, bentoFloatSizeValComp, cx + innerW - flValW, flSizeY, mutedCol, false);
            }
        }
    }

    private void drawElasticPillImmediate(GuiGraphics guiGraphics, int x, int y, int w, int h, float anim, float alpha) {
        float t = Mth.clamp(anim, 0.0F, 1.0F);
        int trackCol = multiplyAlpha(lerpColor(COLOR_TOGGLE_OFF_BG, ClientThemeManager.getAccentArgb(), t), alpha);
        HudManager.drawRoundedRect(guiGraphics, x, y, w, h, h / 2, trackCol);
        int knobH = Math.max(6, h - 4);
        int stretch = Math.round(4.0F * (float) Math.sin(t * Math.PI));
        int knobW = knobH + stretch;
        int knobX = Math.round(Mth.lerp(t, x + 2, x + w - knobW - 2));
        HudManager.drawRoundedRect(guiGraphics, knobX, y + (h - knobH) / 2, knobW, knobH, knobH / 2, multiplyAlpha(0xFFFFFFFF, alpha));
    }

    private void handleClientBentoClick(int mouseX, int mouseY, boolean leftClicked, boolean rightClicked, int bentoTop) {
        if (!leftClicked && !rightClicked) return;

        int gap = 10;
        int fullW = rowWidth;
        int bannerH = 54;
        int bottomYBase = bentoTop + bannerH + gap;
        int leftCardW = (fullW - gap) / 2;
        int rightCardW = fullW - gap - leftCardW;
        int leftCardX = listLeft;
        int rightCardX = leftCardX + leftCardW + gap;
        int pad = 14;

        if (leftClicked) {
        // Top Banner Buttons: "Open Folder" & "Reset Layout"
        int btnH = 26;
        int btnY = bentoTop + (bannerH - btnH) / 2;
        int resetW = 74;
        int folderW = 72;
        int resetX = leftCardX + fullW - resetW - 10;
        int folderX = resetX - folderW - 6;
        if (isHovered(mouseX, mouseY, folderX, btnY, folderW, btnH)) {
            ClientThemeManager.openConfigFolder();
            SoundUtil.playClick();
            return;
        }
        if (isHovered(mouseX, mouseY, resetX, btnY, resetW, btnH)) {
            ClientThemeManager.resetLayout();
            saveConfigNow();
            SoundUtil.playTogglePop(true);
            return;
        }

        // Bottom-Left Card (Appearance)
        int lcx = leftCardX + pad;
        int lInnerW = leftCardW - pad * 2;
        int orbY = bottomYBase + 50;
        for (int i = 0; i < 4; i++) {
            int ox = lcx + i * 34;
            if (isHovered(mouseX, mouseY, ox - 3, orbY - 3, 28, 28)) {
                ClientThemeManager.setAccentIndex(i);
                saveConfigNow();
                SoundUtil.playClick();
                return;
            }
        }
        int opTrackY = bottomYBase + 103;
        if (isHovered(mouseX, mouseY, lcx - 4, opTrackY - 6, lInnerW + 8, 18)) {
            draggingPanelOpacitySlider = true;
            clientOpacitySliderX = lcx;
            clientOpacitySliderW = lInnerW;
            float r = Mth.clamp((float) (mouseX - lcx) / (float) Math.max(1, lInnerW), 0.0F, 1.0F);
            ClientThemeManager.setPanelOpacity(0.55F + r * 0.40F);
            SoundUtil.playClick();
            return;
        }
        int dimY = bottomYBase + 128;
        if (isHovered(mouseX, mouseY, lcx, dimY - 4, lInnerW, 22)) {
            boolean next = !ClientThemeManager.isBackgroundDimEnabled();
            ClientThemeManager.setBackgroundDimEnabled(next);
            saveConfigNow();
            SoundUtil.playTogglePop(next);
            return;
        }

        }

        // Bottom-Right Card (Controls & Mobile)
        int rcx = rightCardX + pad;
        int rInnerW = rightCardW - pad * 2;
        int segY = bottomYBase + 45;
        if (leftClicked && isHovered(mouseX, mouseY, rcx, segY, rInnerW, 20)) {
            int idx = Mth.clamp((mouseX - rcx) * 4 / Math.max(1, rInnerW), 0, 3);
            ClientThemeManager.setGuiScaleIndex(idx);
            saveConfigNow();
            SoundUtil.playClick();
            return;
        }
        int kbY = bottomYBase + 72;
        if (leftClicked && isHovered(mouseX, mouseY, rcx - 4, kbY - 4, rInnerW + 8, 20)) {
            listeningForGuiKeybind = true;
            listeningForPanicKeybind = false;
            waitingForBindRelease = true;
            SoundUtil.playClick();
            return;
        }
        int pkY = bottomYBase + 94;
        if (leftClicked && isHovered(mouseX, mouseY, rcx - 4, pkY - 4, rInnerW + 8, 20)) {
            listeningForPanicKeybind = true;
            listeningForGuiKeybind = false;
            waitingForBindRelease = true;
            SoundUtil.playClick();
            return;
        }
        if (!leftClicked) return;
        int rstY = bottomYBase + 115;
        if (isHovered(mouseX, mouseY, rcx, rstY - 3, rInnerW, 17)) {
            boolean next = !CleanStateManager.isRestoreOnRePress();
            CleanStateManager.setRestoreOnRePress(next);
            saveConfigNow();
            SoundUtil.playTogglePop(next);
            return;
        }
        int flY = bottomYBase + 133;
        if (isHovered(mouseX, mouseY, rcx, flY - 3, rInnerW, 16)) {
            boolean next = !ClientThemeManager.isFloatingButtonEnabled();
            ClientThemeManager.setFloatingButtonEnabled(next);
            saveConfigNow();
            SoundUtil.playTogglePop(next);
            return;
        }
        int flSizeY = bottomYBase + 149;
        if (isHovered(mouseX, mouseY, clientFloatSizeSliderX - 4, flSizeY - 4, clientFloatSizeSliderW + 8, 14)) {
            draggingFloatingSizeSlider = true;
            float r = Mth.clamp((float) (mouseX - clientFloatSizeSliderX) / (float) Math.max(1, clientFloatSizeSliderW), 0.0F, 1.0F);
            ClientThemeManager.setFloatingButtonSize(20.0F + r * 16.0F);
            SoundUtil.playClick();
            return;
        }
    }

    // =========================================================================
    // Dedicated Updater Tab (activeTopTabIndex == 5) — Previous 3 Updates Feed
    // =========================================================================
    private void ensureUpdaterComponents() {
        if (updaterHeaderTitleComp != null) return;
        updaterHeaderTitleComp = Component.literal("Client Updater").withStyle(HudManager.getBoldStyle());
        updaterWhatsNewComp = Component.literal("What's New — Previous 3 Updates").withStyle(HudManager.getBoldStyle());
        updaterRefreshComp = Component.literal("Refresh").withStyle(nunitoRegularStyle);
    }

    private float computeUpdaterCardProgress(int index) {
        float t = Mth.clamp((updaterTabOpenTime - index * 0.04F) / 0.22F, 0.0F, 1.0F);
        float inv = 1.0F - t;
        return 1.0F - inv * inv * inv;
    }

    private void enqueueUpdaterTopBar(int mouseX, int mouseY) {
        ensureUpdaterComponents();
        int accent = ClientThemeManager.getAccentArgb();
        int barY = searchBoxY;
        int barH = searchBoxH;

        enqueueComponentText(updaterHeaderTitleComp, listLeft + 4, barY + 6, COLOR_TEXT_BRIGHT_WHITE);
        int cursorX = listLeft + 4 + this.font.width(updaterHeaderTitleComp) + 8;

        // Current installed version pill
        Component verComp = Component.literal("v" + AutoUpdater.uiGetLocalVersion()).withStyle(nunitoRegularStyle);
        int verW = this.font.width(verComp) + 12;
        drawRoundedRect(cursorX, barY + 3, verW, barH - 6, 6, 0x24FFFFFF);
        enqueueComponentText(verComp, cursorX + 6, barY + 6, 0xFFE5E7EB);
        cursorX += verW + 6;

        // Live status pill (Up to date / Checking... / Restart Ready)
        String statusStr = AutoUpdater.uiGetStatusText();
        Component stComp = Component.literal(statusStr).withStyle(nunitoRegularStyle);
        int stW = this.font.width(stComp) + 12;
        int stBg = AutoUpdater.updateReady
                ? ClientThemeManager.getAccentWithAlpha(0.24F)
                : 0x1EFFFFFF;
        int stFg = AutoUpdater.updateReady ? accent : 0xFF9CA3AF;
        drawRoundedRect(cursorX, barY + 3, stW, barH - 6, 6, stBg);
        enqueueComponentText(stComp, cursorX + 6, barY + 6, stFg);

        // Right-aligned primary action button ("Check Updates" / "Restart to Update") + "Refresh"
        String actionLabel = AutoUpdater.uiGetPrimaryButtonText();
        Component actionComp = Component.literal(actionLabel).withStyle(HudManager.getBoldStyle());
        int actionLabelW = this.font.width(actionComp);
        updaterActionBtnW = Math.max(92, actionLabelW + 18);
        updaterActionBtnH = barH;
        updaterActionBtnX = listRight - updaterActionBtnW;
        updaterActionBtnY = barY;

        int refW = this.font.width(updaterRefreshComp) + 16;
        updaterRefreshBtnW = Math.max(52, refW);
        updaterRefreshBtnH = barH;
        updaterRefreshBtnX = updaterActionBtnX - updaterRefreshBtnW - 6;
        updaterRefreshBtnY = barY;

        boolean hoverRef = isHovered(mouseX, mouseY, updaterRefreshBtnX, updaterRefreshBtnY, updaterRefreshBtnW, updaterRefreshBtnH);
        drawRoundedRect(updaterRefreshBtnX, updaterRefreshBtnY, updaterRefreshBtnW, updaterRefreshBtnH, 7,
                hoverRef ? 0x36FFFFFF : 0x1EFFFFFF);
        int rw = this.font.width(updaterRefreshComp);
        enqueueComponentText(updaterRefreshComp, updaterRefreshBtnX + (updaterRefreshBtnW - rw) / 2,
                updaterRefreshBtnY + 6, hoverRef ? COLOR_TEXT_BRIGHT_WHITE : 0xFFD1D5DB);

        boolean hoverAct = isHovered(mouseX, mouseY, updaterActionBtnX, updaterActionBtnY, updaterActionBtnW, updaterActionBtnH);
        int actBg = AutoUpdater.updateReady
                ? (hoverAct ? lerpColor(accent, 0xFFFFFFFF, 0.16F) : accent)
                : (hoverAct ? 0xFFE2E6F5 : COLOR_PILL_ACTIVE_BG);
        drawRoundedRect(updaterActionBtnX, updaterActionBtnY, updaterActionBtnW, updaterActionBtnH, 7, actBg);
        enqueueComponentText(actionComp, updaterActionBtnX + (updaterActionBtnW - actionLabelW) / 2,
                updaterActionBtnY + 6, 0xFF0B0D10);
    }

    private void rebuildWrappedReleaseCardsIfNeeded(List<AutoUpdater.ReleaseNoteEntry> entries, int maxTextWidth) {
        if (entries == cachedUpdaterReleasesRef && maxTextWidth == lastUpdaterWrapWidth) {
            return;
        }
        cachedUpdaterReleasesRef = entries;
        lastUpdaterWrapWidth = maxTextWidth;
        cachedWrappedReleaseCards.clear();

        if (entries == null || entries.isEmpty() || this.font == null) {
            return;
        }

        int limit = Math.min(3, entries.size());
        for (int i = 0; i < limit; i++) {
            AutoUpdater.ReleaseNoteEntry e = entries.get(i);
            Component tagComp = Component.literal(e.tag).withStyle(HudManager.getBoldStyle());
            Component titleComp = Component.literal(e.title).withStyle(HudManager.getBoldStyle());
            Component dateComp = Component.literal(e.date).withStyle(nunitoRegularStyle);

            List<Component> lines = new ArrayList<>();
            for (String bullet : e.bullets) {
                wrapBulletIntoComponents("• " + bullet, maxTextWidth, lines);
            }
            if (lines.isEmpty()) {
                lines.add(Component.literal("• Maintenance and performance improvements.").withStyle(nunitoRegularStyle));
            }
            int cardH = 34 + lines.size() * 12 + 8;
            cachedWrappedReleaseCards.add(new WrappedReleaseCard(tagComp, titleComp, dateComp, lines, cardH));
        }
    }

    private void wrapBulletIntoComponents(String text, int maxWidth, List<Component> out) {
        if (text == null || text.isEmpty() || this.font == null) return;
        String[] words = text.split("\s+");
        StringBuilder cur = new StringBuilder();
        boolean firstLine = true;
        for (String word : words) {
            if (word.isEmpty()) continue;
            String candidate = cur.length() == 0 ? (firstLine ? word : ("  " + word)) : (cur + " " + word);
            if (this.font.width(Component.literal(candidate).withStyle(nunitoRegularStyle)) > maxWidth && cur.length() > 0) {
                out.add(Component.literal(cur.toString()).withStyle(nunitoRegularStyle));
                cur.setLength(0);
                firstLine = false;
                cur.append("  ").append(word);
            } else {
                cur.setLength(0);
                cur.append(candidate);
            }
        }
        if (cur.length() > 0) {
            out.add(Component.literal(cur.toString()).withStyle(nunitoRegularStyle));
        }
    }

    private void renderUpdaterPanel(GuiGraphics guiGraphics, float dt, int mouseX, int mouseY) {
        ensureUpdaterComponents();
        int accent = ClientThemeManager.getAccentArgb();
        List<AutoUpdater.ReleaseNoteEntry> entries = AutoUpdater.getRecentThreeReleases();
        int cardPad = 14;
        int maxTextWidth = Math.max(140, rowWidth - cardPad * 2);

        rebuildWrappedReleaseCardsIfNeeded(entries, maxTextWidth);

        int sectionHeaderH = 22;
        int cardGap = 8;
        int totalH = sectionHeaderH + 8;
        for (int i = 0; i < cachedWrappedReleaseCards.size(); i++) {
            totalH += cachedWrappedReleaseCards.get(i).cardHeight + cardGap;
        }
        if (cachedWrappedReleaseCards.isEmpty()) {
            totalH += 72;
        }

        updaterMaxScrollOffset = Math.max(0.0F, (float) (totalH - listHeight + 8));
        updaterTargetScrollOffset = Mth.clamp(updaterTargetScrollOffset, 0.0F, updaterMaxScrollOffset);
        updaterScrollOffset = AnimationUtil.lerp(updaterScrollOffset, updaterTargetScrollOffset, 16.0F, dt);

        int cursorY = listTop + 4 - Math.round(updaterScrollOffset);

        // Section Header: "What's New — Previous 3 Updates"
        if (cursorY + 14 >= listTop - 10 && cursorY <= listBottom + 10) {
            guiGraphics.drawString(this.font, updaterWhatsNewComp, listLeft + 4, cursorY + 4, COLOR_TEXT_BRIGHT_WHITE, false);
        }
        cursorY += sectionHeaderH;

        if (cachedWrappedReleaseCards.isEmpty()) {
            int emptyH = 62;
            HudManager.drawGlassCard(guiGraphics, listLeft, cursorY, rowWidth, emptyH, 11, 0xB813161F, 1.0F);
            String msg;
            if (AutoUpdater.isFetchingRecentReleases()) {
                msg = "Fetching previous 3 updates from GitHub...";
            } else if (!AutoUpdater.getRecentReleasesError().isEmpty()) {
                msg = AutoUpdater.getRecentReleasesError();
            } else {
                msg = "No release notes loaded yet. Click Refresh above.";
            }
            Component msgComp = Component.literal(msg).withStyle(nunitoRegularStyle);
            int mw = this.font.width(msgComp);
            guiGraphics.drawString(this.font, msgComp, listLeft + (rowWidth - mw) / 2, cursorY + 27, COLOR_TEXT_DIMMED_GRAY, false);
            return;
        }

        for (int i = 0; i < cachedWrappedReleaseCards.size(); i++) {
            WrappedReleaseCard card = cachedWrappedReleaseCards.get(i);
            float prog = computeUpdaterCardProgress(i);
            int drawY = cursorY + Math.round(10.0F * (1.0F - prog));
            int cardH = card.cardHeight;

            if (drawY + cardH >= listTop - 12 && drawY <= listBottom + 12 && prog > 0.04F) {
                boolean isLatestCard = (i == 0);
                HudManager.drawGlassCard(guiGraphics, listLeft, drawY, rowWidth, cardH, 11,
                        isLatestCard ? 0xC6161B28 : 0xB413161F, prog);

                // Left accent bar on the most recent update card
                if (isLatestCard) {
                    HudManager.drawRoundedRect(guiGraphics, listLeft + 2, drawY + 10, 3, Math.max(12, cardH - 20), 1,
                            multiplyAlpha(accent, prog));
                }

                // Header row: [Tag Pill] Title ...... Date
                int headerY = drawY + 10;
                int tagW = this.font.width(card.tagComp) + 12;
                int tagX = listLeft + cardPad;
                int tagBg = isLatestCard
                        ? ClientThemeManager.getAccentWithAlpha(0.24F * prog)
                        : multiplyAlpha(0x22FFFFFF, prog);
                int tagFg = isLatestCard ? multiplyAlpha(accent, prog) : multiplyAlpha(0xFFD1D5DB, prog);
                HudManager.drawRoundedRect(guiGraphics, tagX, headerY - 2, tagW, 14, 5, tagBg);
                if ((tagFg >>> 24) > 8) {
                    guiGraphics.drawString(this.font, card.tagComp, tagX + 6, headerY + 1, tagFg, false);
                }

                int dateW = this.font.width(card.dateComp);
                int dateCol = multiplyAlpha(0xFF8B94A5, prog);
                if ((dateCol >>> 24) > 8 && dateW > 0) {
                    guiGraphics.drawString(this.font, card.dateComp, listLeft + rowWidth - cardPad - dateW, headerY + 1, dateCol, false);
                }

                int titleCol = multiplyAlpha(0xFFFFFFFF, prog);
                if ((titleCol >>> 24) > 8) {
                    guiGraphics.drawString(this.font, card.titleComp, tagX + tagW + 8, headerY + 1, titleCol, false);
                }

                // Subtle divider between card header and bullet list
                guiGraphics.fill(listLeft + cardPad, drawY + 27, listLeft + rowWidth - cardPad, drawY + 28,
                        multiplyAlpha(0x1CFFFFFF, prog));

                int lineY = drawY + 34;
                int bulletCol = multiplyAlpha(0xFFCBD5E1, prog);
                if ((bulletCol >>> 24) > 8) {
                    for (int l = 0; l < card.wrappedLines.size(); l++) {
                        guiGraphics.drawString(this.font, card.wrappedLines.get(l), listLeft + cardPad, lineY, bulletCol, false);
                        lineY += 12;
                    }
                }
            }
            cursorY += cardH + cardGap;
        }
    }

    private void handleUpdaterTabClick(int mouseX, int mouseY, boolean leftClicked, boolean rightClicked) {
        if (!leftClicked) return;
        if (isHovered(mouseX, mouseY, updaterActionBtnX, updaterActionBtnY, updaterActionBtnW, updaterActionBtnH)) {
            AutoUpdater.uiOnPrimaryButtonClick();
            SoundUtil.playTogglePop(true);
            return;
        }
        if (isHovered(mouseX, mouseY, updaterRefreshBtnX, updaterRefreshBtnY, updaterRefreshBtnW, updaterRefreshBtnH)) {
            AutoUpdater.uiTriggerRefreshAll();
            SoundUtil.playClick();
        }
    }
}
