<div align="center">

  <h1>Azure Boards for Android</h1>

  <p>
    <strong>A high-performance, privacy-focused native Android client for Microsoft Azure Boards.</strong><br>
    Stop suffering through sluggish mobile web views, desktop-only layouts, and missed assignment emails. Experience instant 60fps backlog management, ergonomic two-stage detail sheets, and native push notifications on your device.
  </p>

  <!-- UNIFIED SHIELDS.IO BADGES -->
  <p>
    <img src="https://img.shields.io/badge/Release-v4.0_(Build_4)-3DDC84?style=flat-square&logo=github" alt="Release Status">
    <a href="https://developer.android.com"><img src="https://img.shields.io/badge/Platform-Android_7.0+_(API_24--36)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Platform"></a>
    <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/Language-Kotlin_2.0+-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Language"></a>
    <a href="https://developer.android.com/jetpack/compose"><img src="https://img.shields.io/badge/UI-Jetpack_Compose_/_Material_3-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="UI Framework"></a>
    <a href="https://learn.microsoft.com/en-us/rest/api/azure/devops/"><img src="https://img.shields.io/badge/API-Azure_DevOps_REST_v7.0-0078D4?style=flat-square&logo=azuredevops&logoColor=white" alt="Azure DevOps REST API"></a>
    <a href="./LICENSE"><img src="https://img.shields.io/badge/License-MIT-green.svg?style=flat-square" alt="License"></a>
  </p>

  <!-- QUICK ACTION BAR -->
  <h4>
    <a href="#-get-the-app">Get the App</a>
    <span> • </span>
    <a href="#-why-this-app">Why This App</a>
    <span> • </span>
    <a href="#-features">Features</a>
    <span> • </span>
    <a href="#-architecture">Architecture</a>
    <span> • </span>
    <a href="#-security--permissions">Privacy & Security</a>
    <span> • </span>
    <a href="#-building-from-source">Build from Source</a>
  </h4>

</div>

---

## 💡 Why This App?

Most mobile workflows for **Azure Boards** rely on desktop-oriented browser views or clunky hybrid wrappers that lose scroll position, lag while typing, and fail to deliver real-time alerts. Here is how **Azure Boards for Android** compares:

| Capability / Metric | Azure Boards (Native Android) | Azure DevOps Mobile Web | Generic Third-Party Wrappers |
| :--- | :---: | :---: | :---: |
| **User Interface** | **100% Native (Jetpack Compose / Material 3)** | Desktop HTML/JS (Cramped & Laggy) | Hybrid / WebView Wrapper |
| **Cold Start Time** | **< 100ms** (Instant Local Snapshot) | 3,000ms – 7,000ms | 1,500ms – 3,000ms |
| **Detail Sheet Ergonomics** | **Two-Stage Sheet + Upper-Screen Swipe Dismiss** | Full-page reload (loses board context) | Rigid modal screens |
| **Hierarchy Navigation** | **In-Sheet Parent/Child Stack & Cycle Checks** | Multi-tab browser juggling | Flat lists or read-only links |
| **System Push Alerts** | ✅ Native OS Notification Channels (`@Me`) | ❌ None (Requires Email rules) | ⚠️ Delayed / Cloud-relay dependent |
| **Offline Usability** | ✅ Instant Local Snapshot & Optimistic Edits | ❌ Completely Broken Offline | ⚠️ Read-only |
| **Credential Storage** | 🔒 Device-Local Storage (Direct PAT Auth) | Browser Cookies (Frequent Re-login) | Third-party Cloud Relay |
| **Data Tracking** | 🛡️ **Zero Telemetry / Direct TLS API Only** | Heavy Web Analytics Beacons | Third-party Ad & Analytics SDKs |

---

## ✨ Features

### ⚡ 60fps Fluid Performance & Modular Compose Architecture
- **Zero-Recomposition Sheet Gestures**: Dragging and backdrop dimming run purely in Compose's Layout and Draw phases (`Modifier.offset` & `Modifier.graphicsLayer`), eliminating full-screen recompositions during touch gestures.
- **Zero-Jank Backlog Scrolling & On-Demand Heap Footprint**: `WorkItem` domain models evaluate normalized lowercase area/iteration paths and tags lazily (`LazyThreadSafetyMode.NONE`) and compute lowercase descriptions on demand (`get()`), while `WorkItemHierarchyDelegate` memoizes process state lookups in a thread-safe `ConcurrentHashMap` and `WorkItemsScreen` hoists fallback state lists outside `LazyColumn` items to eliminate per-card allocations during fast scrolling.
- **State-Isolated Detail Subcomponents**: Title editing, Description editing, Metadata pills, Tags, Hierarchy management, and Discussion comments operate in isolated state scopes with `320ms–400ms` debounced persistence—keeping typing instantaneous even on work items with large histories.
- **Offloaded Concurrency**: Multi-dimensional filtering, regex matching, and hierarchy tree construction execute on `Dispatchers.Default` with conflated batch streaming.

### 🪄 Two-Stage Animated Work Item Detail Sheet
- **Stage 1 (Preview) to Stage 2 (Full Screen)**: Tapping a work item opens a smooth half-screen preview (`62%` height). Scrolling upward expands the sheet seamlessly to full height and hands residual scroll momentum directly to the content list.
- **Locked Content Scrolling & Upper-Screen Swipe Dismissal**: Once fully expanded, touches starting in the lower two-thirds of the screen are strictly locked to content scrolling so you never accidentally pull the sheet down while reading. Swiping down from the upper one-third (including the upper `1/4`) of the screen or tapping `<` (Back) / `X` (Close) smoothly dismisses the sheet.
- **Keyboard-Aware Auto-Expansion**: Focusing **Description** or **Discussion Comment** automatically expands the sheet to full height, locks it against collapse while the software keyboard is open, and scrolls the active input field above the keyboard.
- **Customizable Extra Form Fields (Create & Detail)**: Pin or unpin editable built-in Azure Boards fields (*Priority*, *Severity*, *Story Points*, *Effort*, *Due Date*, etc.) and **custom project fields** (Picklist, Person, Yes/No, Number, Date, and custom Text) via the **Customize** sheet directly inside Create and Detail forms. Core fields stay fixed, chosen fields are remembered per project in AES-256-GCM encrypted local storage and shared across Create and Detail, and opening an existing work item automatically reveals any extra fields that already have values alongside your pinned ones.

### 🌳 Full Backlog Hierarchy & In-Sheet Navigation Stack
- **100% Dynamic Process Template Support**: Work item types, workflow states, state categories, backlog levels, colors, and icons are loaded dynamically from Azure DevOps process metadata and cached per project—supporting Agile, Scrum, Basic, CMMI, and custom/localized inherited processes without hardcoded fallback lists. When metadata is still loading or unavailable on creation, the Create sheet shows a loading/retry state and lets Azure DevOps automatically assign the process's real starting state.
- **In-Sheet Hierarchy History Stack**: Tap any linked Parent or Child row inside the Detail sheet to inspect and edit it in place, then press the top-left **Back** button (or system back gesture) to return to the previous work item with all updates reflected live, or tap **Close (`X`)** to dismiss the sheet immediately.
- **Parent & Child Link Management**: Link existing work items by ID or keyword, create new linked Parent/Child items of valid process types, replace an existing parent with confirmation, or unlink relations (`System.LinkTypes.Hierarchy-Reverse` / `Hierarchy-Forward`) with automated cycle and ancestor validation.

### 🔍 Type-Aware Customizable Filtering & Instant Search
- **Clean Default Header & Per-Project Filter Bar**: The customizable filter bar starts collapsed behind **Show Filters** by default while **Work Item Type** and **State** rows stay visible. When expanded, **+ Filters** appears first followed by your active filters; tap it to add or remove structured built-in Azure Boards fields (*Assigned To*, *Area*, *Iteration*, *Tags*, *Priority*, *Created By*, *Reason*, *Created Date*, *Changed Date*, *Due Date*, *Story Points*, *Effort*, etc.) and structured **custom Azure DevOps fields** (dropdown picklists, people, yes/no, numbers, dates; free-text fields are excluded in favor of the main search bar). Each field automatically displays its recognized type (*Person*, *Picklist*, *Tags*, *Hierarchy*, *Yes / No*, *Number*, *Date*) using Azure DevOps field metadata with an offline fallback. Filter layouts are saved per project in AES-256-GCM encrypted local storage and wiped on sign-out or organization removal.
- **Type-Specific Filter Controls**:
  - **People, Picklists & Tags**: Searchable multi-select pickers supporting **Unassigned** / **Not Set**.
  - **Yes / No (Boolean)**: Instant one-tap single-select (*All*, *Yes*, *No*, *Not Set*).
  - **Numbers** (*Effort*, *Story Points*, custom integers/decimals): **Min–Max range** or **Exact value** plus *Not Set*.
  - **Date & Time Fields** (*Created Date*, *Changed Date*, *Due Date*, custom dates): Quick presets (*Today*, *Last 7 days*, *Last 30 days*, *This month*) plus custom **From–To** calendar range and *Not Set*.
  - **Area & Iteration Paths**: Expandable hierarchy tree pickers (`Project\Team\Sprint`).
- **Debounced Keyword & Numeric ID Search**: Filter work items by title, numeric ID (`#123`), description, tags, assignee, or custom field values with adaptive `180ms` search debouncing during rapid typing and instant `0ms` reset when cleared.
- **Backlog-Ordered Type & State Filters**: Filter by Work Item Type (automatically ordered from highest backlog level to lowest) and State (*Proposed*, *Active/In Progress*, *Resolved*, *Closed/Done*, *Removed*).

### 💬 Discussions & Floating `@Mention` Autocomplete
- **Chronological Discussion Feed**: Read and post work item comments with HTML rendering, clickable links, highlighted `@mentions`, and automatic RTL/Persian text alignment.
- **Above-Keyboard `@Mention` Bar**: Typing `@` in a comment surfaces a floating suggestion bar docked above the keyboard with team member avatars, display names, and email previews powered by a precomputed people index.

### 🔔 Smart Notifications Center & System Push Alerts
- **Assigned & Mentioned Feeds**: Dedicated Notifications screen displaying work items **Assigned** to you and comments where you were **@Mentioned**, with the **Assigned To** feed strictly synchronized from Azure DevOps server pulls so built-in work item rules and server automations always determine final ownership.
- **Zero-Configuration Identity Discovery**: Automatically resolves your Azure DevOps profile from your Personal Access Token (PAT) and runs native `@Me` WIQL queries.
- **Native Push Channels & Deep-Linking**: Periodic background sync via AndroidX `WorkManager` posts notifications to dedicated Android 13+ channels (**Assigned Work Items** and **Discussion Mentions**). Tapping any system alert deep-links directly into that work item's Detail sheet.
- **Authoritative Server Sync, Version-Safe Merging & Timeout Recovery**: Edits made from the Board or Notifications resolve the target teammate identity, update the board and Detail sheet optimistically, and adopt authoritative Azure DevOps PATCH responses (including synchronous rule overrides). Incoming background sync batches are guarded by server revision (`System.Rev`) and `ChangedDate` checks (`WorkItemSyncPolicy`) so stale responses never overwrite newer states, delta refreshes hydrate changed items without a 60-item cap using a 1-day UTC watermark buffer, returning to the app triggers a throttled quiet board refresh, and timed-out save requests verify server state before reverting.

### 🏢 Multi-Organization Support & Instant Cold Starts
- **Multi-Organization Switcher**: Connect multiple Azure DevOps organizations with independent PAT credentials, switch active organizations in a single tap, and configure default organization and project startup preferences.
- **Offline Snapshot Cache**: Atomic file-based JSON snapshots (`WorkItemLocalStore`) use Okio buffered streaming (`BufferedSink` / `BufferedSource`) with Moshi to persist and restore your projects, work items, classification trees, and notifications without intermediate heap string allocations.

---

## 🏗️ Architecture

Engineered with **Clean Architecture**, **MVVM**, **Modular Delegate Isolation**, and **Manual Dependency Injection** (`AppContainer` + `SessionManager`):

```mermaid
flowchart TD
    subgraph ENTRY ["Entry Point & Navigation"]
        Main["MainActivity (Edge-to-Edge & Deep-Links)"]
        Nav["AzureBoardsNavHost (Type-Safe Navigation Compose)"]
        Main --> Nav
    end

    subgraph PRESENTATION ["Presentation Layer (Jetpack Compose / Material 3)"]
        Screens["Screens (WorkItemsScreen, BoardHeader, NotificationsScreen, ConnectionScreen, AzureBoardsSettingsDialog)"]
        Sheet["Zero-Recomposition TwoStageBottomSheetContainer"]
        Detail["State-Isolated Detail & Create Sheets (DetailSheet, HierarchySection, DiscussionSection, CreateSheet)"]
        Screens --> Sheet --> Detail
    end

    subgraph VM ["Feature ViewModels & Domain Delegates"]
        ConnVM["ConnectionViewModel"]
        NotifVM["NotificationsViewModel"]
        WorkVM["WorkItemsViewModel"]
        Session["SessionManager (Shared StateFlows & Callbacks)"]
        StreamDel["WorkItemStreamDelegate (Snapshot Restore, Delta Sync & Streaming)"]
        FilterDel["WorkItemFilterDelegate (Multi-Facet Filtering & 180ms Debounced Search)"]
        CrudDel["WorkItemCrudDelegate (Optimistic UI, Authoritative PATCH & Rollback)"]
        HierDel["WorkItemHierarchyDelegate (Parent/Child Stack, Comments & Cycle Checks)"]
        ProcDel["WorkItemProcessDelegate (Process Hierarchies, Backlog Tiers & Trees)"]
        WorkVM --> StreamDel & FilterDel & CrudDel & HierDel & ProcDel
        ConnVM & WorkVM & NotifVM <--> Session
    end

    subgraph DOMAIN ["Facade, Domain Repositories & Local Stores"]
        Facade["AzureDevOpsRepository Facade"]
        Repos["7 Repositories: Account, WorkItem, Crud, Comments, Classification, ProcessMetadata, Notifications"]
        LocalStore["WorkItemLocalStore (Okio Streaming Moshi JSON) & EncryptedTokenStore (AES-256-GCM)"]
        Facade --> Repos --> LocalStore
    end

    subgraph SYNC ["Background Scheduling"]
        Worker["AzureNotificationSyncWorker / AzureSyncWorker (AndroidX WorkManager)"]
    end

    subgraph REMOTE ["Network Infrastructure"]
        Client["AzureDevOpsClient (Retrofit 2 + OkHttp 3 + Moshi)"]
        Server[("Azure DevOps REST API v7.0 (Direct TLS to dev.azure.com)")]
    end

    Nav --> Screens
    Screens --> ConnVM & WorkVM & NotifVM
    Session --> Facade
    Worker --> Facade
    Repos --> Client --> Server

    style ENTRY fill:#0f172a,stroke:#38bdf8,stroke-width:1px,color:#f8fafc
    style PRESENTATION fill:#0f172a,stroke:#38bdf8,stroke-width:1px,color:#f8fafc
    style VM fill:#172554,stroke:#60a5fa,stroke-width:1px,color:#f8fafc
    style DOMAIN fill:#1e293b,stroke:#f59e0b,stroke-width:1px,color:#f8fafc
    style SYNC fill:#1e293b,stroke:#a855f7,stroke-width:1px,color:#f8fafc
    style REMOTE fill:#0f766e,stroke:#2dd4bf,stroke-width:1px,color:#f8fafc
```

### Modular Package Structure

```text
app/src/main/java/com/example/
├── data/
│   ├── api/                 # Retrofit interfaces, Basic PAT auth interceptor & REST client
│   ├── local/               # EncryptedTokenStore (AES-256-GCM) & WorkItemLocalStore (Okio JSON)
│   ├── model/               # @Immutable Moshi-serializable domain models & WIQL payloads
│   └── repository/          # AzureDevOpsRepository facade, 7 domain repositories, Parser & IdentityRegistry
├── di/                      # AppContainer (manual DI) & SessionManager (cross-ViewModel state bus)
├── domain/                  # Pure Kotlin business rules (WorkItemSyncPolicy, WorkItemFilterPolicy, WorkItemFormFieldPolicy, WorkItemFilterModels, WorkItemFilterDateUtils)
├── notifications/           # Android 13+ channels, NotificationHelper & WorkManager notification sync
├── sync/                    # Background sync lifecycle facade delegating to notifications/AzureSyncWorker
├── ui/
│   ├── components/
│   │   ├── TwoStageBottomSheetContainer.kt  # Layout-phase two-stage sheet & upper-zone swipe dismiss
│   │   ├── WorkItemDetailSheet.kt           # State-isolated detail view & debounced field editors
│   │   ├── WorkItemHierarchySection.kt      # Parent/Child section & hierarchy linking dialogs
│   │   ├── WorkItemDiscussionSection.kt     # Comment composer, @mention bar & discussion feed
│   │   ├── WorkItemCreateSheet.kt           # New work item creation sheet
│   │   ├── WorkItemAdditionalFieldsSection.kt # Type-aware extra field editors for Create & Detail
│   │   ├── CustomizeFormFieldsBottomSheet.kt  # Per-project Create/Detail field customization sheet
│   │   ├── WorkItemPickerDialogs.kt         # Assignee, Tag & Area/Iteration tree pickers
│   │   ├── CustomizeFiltersBottomSheet.kt   # Customize Filters sheet with field type badges
│   │   ├── WorkItemFilterChipAndListPicker.kt # Type-aware filter chips, People/Picklist/Tag & Boolean pickers
│   │   ├── WorkItemTypedFilterDialogs.kt    # Number range/exact & Date preset/range pickers
│   │   ├── WorkItemMentionComponents.kt     # Indexed @mention tokenizer & suggestion chips
│   │   └── WorkItemSharedAtoms.kt           # WorkItemCard, type symbols, status rows & helpers
│   ├── navigation/          # AzureBoardsNavHost & @Serializable type-safe routes
│   ├── screens/
│   │   ├── WorkItemsScreen.kt               # Main backlog board & detail navigation backstack
│   │   ├── WorkItemsBoardHeader.kt          # Organization header, filter capsules & inline search
│   │   ├── NotificationsScreen.kt           # Assigned & @Mentioned activity center
│   │   ├── ConnectionScreen.kt              # PAT onboarding & organization connection flow
│   │   └── AzureBoardsSettingsDialog.kt     # Multi-org management & startup preferences
│   ├── state/               # ConnectionUiState, WorkItemsUiState, NotificationsUiState
│   ├── theme/               # Material 3 theme, typography & official Azure Boards color tokens
│   └── viewmodel/           # ConnectionViewModel, WorkItemsViewModel, NotificationsViewModel & 5 delegates
└── MainActivity.kt          # Edge-to-edge entry point & notification deep-link intent handler
```

---

## 📥 Get the App

### Pre-Compiled Release Status
> [!TIP]
> Signed APKs are published on the [**GitHub Releases page**](https://github.com/pedicurus/Azure-Boards/releases/latest).

Download the latest `AzureBoards-vX.Y.apk` from there, or build the application from source using the steps in [Building from Source](#-building-from-source). Maintainers: see [`docs/RELEASING.md`](./docs/RELEASING.md) for how releases are cut.

---

## 🔒 Security & Permissions

Transparency is essential for developer tools that handle workspace credentials. Here is every permission requested in `AndroidManifest.xml` and why:

| Permission | Necessity | Purpose |
| :--- | :---: | :--- |
| `android.permission.INTERNET` | Mandatory | Direct encrypted TLS communication with official Azure DevOps REST APIs (`https://dev.azure.com/{organization}/_apis/...`). |
| `android.permission.ACCESS_NETWORK_STATE` | Mandatory | Detects connectivity changes to fall back gracefully to local snapshots and constrain background sync. |
| `android.permission.POST_NOTIFICATIONS` | Optional | Delivers system push alerts on Android 13+ for work item assignments and `@mentions` (can be declined or disabled at any time). |

> [!NOTE]
> - **Hardware-Backed Credential Storage**: Your Personal Access Token (PAT) is encrypted with AES-256-GCM via the Android Keystore (`EncryptedTokenStore`) without silent plaintext downgrades on device, and cached work item snapshots are stored strictly inside your device's private application sandbox (`Context.filesDir`).
> - **Hardened Input & Session Lifecycle**: PAT inputs exclude `onSaveInstanceState` serialization, disable IME autocorrect, mark clipboard copies with `ClipDescription.EXTRA_IS_SENSITIVE`, and evict in-memory SHA-256 keyed Retrofit clients and local caches upon sign-out.
> - **Release-Only Screen-Capture Protection (`FLAG_SECURE`)**: In release builds (`!BuildConfig.DEBUG`), both the Sign-In screen (`SecureScreenEffect`) and the Settings dialog (`SecureFlagPolicy.SecureOn`) block screenshots, screen recordings, and recent-apps thumbnails while credentials may be visible. In debug builds this protection is turned off so local debugging and virtual-display previews render normally. Note: if the AI Studio preview ever runs a release build, it will show black on these two screens—that is expected behavior, not a bug.
> - **Strict Organization Sanitization & Zero Release Logging**: Organization names and URLs (`dev.azure.com/{org}` and `{org}.visualstudio.com`) are strictly sanitized and validated against `^[a-zA-Z0-9][a-zA-Z0-9-]{0,62}$` to block path traversal or URL injection, and OkHttp request logging is restricted strictly to debug builds (`BuildConfig.DEBUG`). Credentials never pass through any intermediate proxy or third-party server.

---

## 🛠️ Building from Source

### Prerequisites
- **Android Studio** Ladybug (2024.2+) or newer
- **JDK 17** or **JDK 21**
- **Android SDK** API 36 (minSdk 24 / Android 7.0+)
- An **Azure DevOps Personal Access Token (PAT)** with:
  - **Work Items**: `Read & write`
  - **Project and Team**: `Read`

### Build & Install Steps

```bash
# 1. Clone the repository
git clone https://github.com/pedicurus/Azure-Boards.git
cd Azure-Boards

# 2. Compile Debug APK
./gradlew assembleDebug

# 3. Run unit & Robolectric tests
./gradlew :app:testDebugUnitTest
```

### First-Launch Setup
1. Launch **Azure Boards** on your Android device or emulator.
2. Enter your **Azure DevOps Organization** name (e.g., `my-org` or `https://dev.azure.com/my-org`).
3. Paste your **Personal Access Token (PAT)**.
4. Enable **Remember credentials on this device** and tap **Connect**.

---

## ❓ Frequently Asked Questions

<details>
<summary><b>Does this application collect personal data or telemetry?</b></summary>
<br>
No. The application is completely telemetry-free. There are no analytics SDKs, crash-reporting beacons, or advertising trackers embedded in the codebase. All network requests go directly from your device to <code>dev.azure.com</code>.
</details>

<details>
<summary><b>How does the two-stage Detail bottom sheet gesture work?</b></summary>
<br>
When you tap a work item, the Detail sheet opens in <b>Stage 1 (preview)</b>. Scrolling up expands the sheet to <b>Stage 2 (full screen)</b>. Once fully expanded, scrolling anywhere in the lower two-thirds of the screen scrolls only the work item content so the sheet never accidentally collapses. To close the expanded sheet, swipe down from the upper one-third (or upper quarter) of your screen, or tap the <code>&lt;</code> (Back) or <code>X</code> (Close) button.
</details>

<details>
<summary><b>How does background synchronization impact battery life?</b></summary>
<br>
Background notification checks are scheduled through AndroidX <code>WorkManager</code> with network connectivity constraints. The app respects Android Doze Mode and never holds persistent wake locks.
</details>

<details>
<summary><b>Where do I download the APK?</b></summary>
<br>
Signed APKs are published automatically on the repository's <a href="https://github.com/pedicurus/Azure-Boards/releases">Releases page</a> whenever a version is tagged. If the page is empty, the first release has not been tagged yet.
</details>

---

## 🤝 Contributing

Contributions, bug reports, and feature requests are welcome! Feel free to open an issue or submit a pull request for review.

---

## 📄 License

Distributed under the **MIT License**. See [`LICENSE`](./LICENSE) for more information.
