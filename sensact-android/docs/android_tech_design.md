# Android Technical Specification
**Document Version**: v2.1
**Last Updated**: 2025-10-27
**Status**: Team baseline draft

---

## Executive Summary

This document defines the **baseline engineering standard** for `sensact-android`. It is a runtime-first specification: Android is expected to close the loop from login and device registration to capability execution, artifact upload, and job result write-back. The document favors pragmatic layering over ceremonial abstraction and should be read together with the runtime design in [sensact-android-runtime.md](/Users/luolingfeng/Sensact/docs/sensact-android-runtime.md).

### Key Highlights
✅ Modern tech stack (Compose, Ktor, Koin, MVVM)
✅ Clean architecture with pragmatic layer separation
✅ Runtime-first business flow for Android v1
✅ Explicit `UseCase` limits and anti-patterns
✅ Performance, security, and testing baselines

### Product Scope
- **v1**: `Supabase Auth`, device registration, capability sync, job subscription/execution, `camera_capture`, `find_contact`, `screen_capture`, artifact upload, blocked reason reporting
- **v2**: realtime media and `WebRTC` transport formalization
- **v3**: advanced action and stream inference expansion

---

## 1. Architecture Principles

### 🎯 Design Philosophy

| Principle | Implementation | Adoption Level | Notes |
|-----------|----------------|----------------|-------|
| **SOLID** | ✅ Excellent | 9/10 | Clear examples with Kotlin idioms |
| **SSOT** | ✅ Excellent | 9/10 | ViewModel as single source of truth enforced |
| **UDF** | ✅ Excellent | 9/10 | Explicit data flow with diagrams |
| **Dependency Inversion** | ✅ Excellent | 9/10 | Interfaces in domain, impl in data |
| **Clean Architecture** | ✅ Excellent | 8.5/10 | Proper layer separation without forcing every optional layer |

#### Business Priority

Android 的默认主线不是“先把 UI 组织好”，而是先把 runtime 业务闭环做稳。优先级固定为：

1. `Supabase Auth` 登录态与 token 刷新
2. 设备注册、snapshot、capability sync
3. `JobSubscriptionManager -> JobExecutor -> CapabilityHandler`
4. `camera_capture` / `find_contact` / `screen_capture`
5. `ArtifactPipeline`
6. 诊断和权限状态反馈

任何 UI、导航、抽象层设计都不能破坏这条主线。

#### Strengths
- **Clear Visual Diagrams**: Architecture flow diagrams enhance understanding
- **Anti-pattern Documentation**: Shows both ✅ correct and ❌ incorrect implementations
- **Kotlin-First**: Examples use modern Kotlin features (sealed classes, coroutines, Flow)
- **Responsibility Matrix**: Explicit "禁止事项" prevents common architectural violations
- **Pragmatic Layering**: Architectural boundaries matter more than adding extra wrapper layers

#### Example: UDF Implementation
```
┌─────────────┐
│  Composable │
└──────┬──────┘
       │ Event
       ▼
┌─────────────┐
│  ViewModel  │
└──────┬──────┘
       │ Data Op
       ▼
┌─────────────┐
│ Repository  │
└──────┬──────┘
       │ StateFlow
       ▼
    UiState
```

**Default path**: `Composable -> ViewModel -> Repository -> UiState`

**Complex path only when justified**: `Composable -> ViewModel -> UseCase -> Repository(s) -> UiState`

#### UseCase Usage Policy

`UseCase` is an **optional orchestration layer**, not a required layer in every feature. The default implementation path in this codebase is `ViewModel -> Repository`.

**Allowed only when at least one condition is true**
- Orchestrating two or more repositories or data sources
- Defining business workflows with transaction boundaries, idempotency, retry, or compensation
- Reusing the same stable business rule across multiple entry points
- Hosting domain logic that must exist independently from a specific UI lifecycle

**Do not create a UseCase for**
- Simple pass-through calls to a single repository
- Basic CRUD, refresh, load-more, or detail-fetch operations
- Parameter renaming, DTO forwarding, or empty wrappers
- Adding `operator fun invoke()` only to look more "Clean Architecture"

**Architecture rule**
- Clear dependency direction matters more than the number of layers
- A missing `UseCase` is not an architectural regression if responsibilities remain clear
- Over-encapsulation increases navigation cost, boilerplate, and maintenance overhead

#### UseCase Decision Table

| Scenario | UseCase? | Why |
|----------|----------|-----|
| Load list from one repository | ❌ No | ViewModel can call repository directly |
| Refresh local + remote with merge policy | ✅ Yes | Cross-source orchestration belongs outside UI |
| Submit order + inventory check + payment orchestration | ✅ Yes | Multi-step business workflow with coordination |
| Get detail by id from one repository | ❌ No | Single data fetch is not orchestration |
| Map repository result to UI-only state | ❌ No | UI mapping belongs in ViewModel / mapper, not a UseCase |

#### Examples

```kotlin
// ✅ Recommended: simple feature, ViewModel talks to one repository directly
class ItemListViewModel(
    private val repository: ItemRepository,
) : ViewModel() {
    fun refresh() = viewModelScope.launch {
        repository.refresh()
    }
}

// ✅ Recommended: use a focused UseCase only for orchestration
class SyncItemsUseCase(
    private val remoteRepository: RemoteItemRepository,
    private val localRepository: LocalItemRepository,
) {
    suspend fun execute() {
        val remoteItems = remoteRepository.fetchLatest()
        localRepository.replaceAll(remoteItems)
    }
}

// ❌ Anti-pattern: wrapper with no business value
class RefreshItemsUseCase(
    private val repository: ItemRepository,
) {
    suspend operator fun invoke() = repository.refresh()
}

// ❌ Anti-pattern: abstract base class for ceremonial layering
abstract class BaseUseCase<in P, out R> {
    abstract suspend operator fun invoke(param: P): R
}
```

---

## 2. Module Structure & Dependency Management

### 🏗️ Multi-Module Architecture

**Current Maturity**: Existing WebRTC vertical slice with runtime modules still to be built

#### Current Modules
```
app ──▶ webrtc/compose ──▶ webrtc/core
```

当前已落地模块：
- `app`: application shell, theme, top-level entry
- `webrtc/core`: signaling + runtime controller
- `webrtc/compose`: route / ViewModel / UiState / WebRTC feature UI

#### Required Runtime Backbone
未来 Android 端必须沿以下主线演进：

```text
app
runtime-core
runtime-data
runtime-capability
runtime-media
runtime-diagnostics

webrtc/core
webrtc/compose
```

#### Strengths
✅ Current `webrtc` slice already separates runtime and Compose concerns
✅ `app` 仍保持为轻量壳层
✅ 现有实现可作为 future runtime media capability 的参考

#### Current Gaps
❌ Runtime backbone modules still exist only as design intent
❌ v1 capability handlers are not yet first-class modules
❌ `webrtc` 结构还不能直接代表 camera / contacts / screenshot 主线

#### Hard Rules
- `webrtc` 是现有特化能力模块，不是未来所有功能的结构模板
- 新的 runtime 能力优先落到 `runtime-*` 主线模块
- 不允许把 camera / contacts / screenshot / artifact / job 逻辑堆回 `app`

---

## 3. Tech Stack Standards

### 📚 Technology Baseline

| Component | Choice | Version         | Decision | Maturity |
|-----------|--------|-----------------|----------|----------|
| **Language** | Kotlin | 2.0+            | ✅ Excellent | Stable |
| **UI** | Jetpack Compose | BOM 2025.11.00+ | ✅ Excellent | Production |
| **Auth / Backend** | Supabase Auth + PostgREST | 3.4+ | ✅ Required | Stable |
| **Network** | Ktor Client | 3.4+            | ✅ Good | Stable |
| **DI** | Koin | 4.0+            | ✅ Good | Stable |
| **Camera** | CameraX | 1.5+ | ✅ Required for v1 | Stable |
| **Realtime Media** | WebRTC Android SDK | 137.x | ✅ Required for media features | Stable |
| **Local Storage** | Room / DataStore | 2.8+ / current | ✅ Optional, by feature need | Mature |
| **Async** | Coroutines + Flow | 1.9+            | ✅ Excellent | Mature |

#### Version Management Strategy
✅ **libs.versions.toml** centralization
✅ **Upgrade cadence** properly risk-categorized:
- 🔴 Security patches: 24h
- 🟡 Patch versions: Monthly
- 🟢 Minor versions: Quarterly
- 🔵 Major versions: Bi-annual with RFC

#### Considerations
- **Koin vs Hilt**: Koin chosen for simplicity, acceptable trade-off
- **Ktor vs Retrofit**: Ktor for Kotlin-first approach, valid choice
- **Supabase**: Android runtime uses Supabase as auth and data access baseline
- **CameraX**: preferred v1 capture stack for `camera_capture`
- **WebRTC**: current specialized media capability, future v2 backbone for realtime transport

---

## 4. UI Layer Design (Compose + MVVM)

### 🎨 State Management Standards

**Current Maturity**: Recommended baseline

#### State Management Pattern
```kotlin
// ViewModel: Single Source of Truth
class ItemListViewModel : ViewModel() {
    // ✅ Immutable state exposure
    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    // ✅ One-time events via Channel
    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
}

// Screen: Stateful composition
@Composable
fun ItemListScreen(viewModel: ItemListViewModel = koinViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Event handling with LaunchedEffect
}

// Content: Stateless composition with @Preview
@Composable
private fun ItemListContent(/* ... */) { /* Pure function */ }
```

#### Strengths
✅ **State Hoisting**: Proper separation of stateful Screen vs stateless Content
✅ **Immutability**: `@Immutable` data classes with `StateFlow<UiState>`
✅ **Event Handling**: `Channel` for one-time effects (Toast, navigation)
✅ **Performance**: `remember`, `derivedStateOf`, stable types documented
✅ **Anti-patterns**: Clear examples of what NOT to do

#### Anti-Patterns Documented
❌ Composable directly modifying state
❌ ViewModel exposing `mutableStateListOf` (mutable state)
❌ Business logic in Composable functions
❌ Missing `derivedStateOf` for computed values

#### Minor Gaps
⚠️ **SavedStateHandle**: No guidance for process death scenarios
⚠️ **Navigation State**: NavController in ViewModel debate not addressed
⚠️ **Compose Compiler**: No mention of strong skipping mode or stability configuration

### 🧭 Navigation 3 Adoption Plan

To strengthen the navigation guidance, align the spec with the official [Android Navigation 3](https://developer.android.com/guide/navigation/navigation-3) playbook:

1. **Platform & Catalog Prereqs**  
   - Set `compileSdk`/`targetSdk` ≥ 36.  
   - Ensure the version catalog defines `androidx.navigation3: navigation3-runtime/ui`, `androidx.lifecycle:lifecycle-viewmodel-navigation3`, and `androidx.compose.material3.adaptive:adaptive-navigation3` with matching `nav3Core`/`material3AdaptiveNav3` entries.  
   - Apply `org.jetbrains.kotlin.plugin.serialization` so `@Serializable` route keys are auto-generated.

2. **Module Dependencies**  
   ```kotlin
   plugins {
       alias(libs.plugins.kotlin.serialization)
   }

   dependencies {
       implementation(libs.androidx.navigation3.runtime)
       implementation(libs.androidx.navigation3.ui)
       implementation(libs.androidx.lifecycle.viewmodel.navigation3)
       implementation(libs.androidx.material3.adaptive.navigation3)
       implementation(libs.kotlinx.serialization.core)
   }
   ```

3. **Compose Routing Model**  
   - Represent destinations as stable route objects (`data object Home`, `data class Product(val id: String)`), maintain a `SnapshotStateList` as the back stack, and render it with `NavDisplay` + `entryProvider`.  
   - Example:
   ```kotlin
   val backStack = remember { mutableStateListOf<Any>(Home) }

   NavDisplay(
       backStack = backStack,
       onBack = { backStack.removeLastOrNull() },
       entryProvider = { key ->
           when (key) {
               is Home -> NavEntry(key) { HomeContent(onProductClick) }
               is Product -> NavEntry(key) { ProductContent(key.id) }
               else -> NavEntry(Unit) { Text("Unknown route") }
           }
       }
   )
   ```

4. **Adaptive Navigation**  
   - Flag detail scenes with `metadata = TwoPaneScene.twoPane()` and provide `sceneStrategy = rememberTwoPaneSceneStrategy()` so large screens automatically render master-detail layouts.  
   - Document fallback to `SinglePaneSceneStrategy` and ensure back stack trimming logic (`removeLastOrNull`) keeps state synchronized across panes.

5. **Testing & Migration Notes**  
   - Add Compose UI tests covering `NavDisplay` back-stack mutations.  
   - Provide a migration checklist (replace NavController APIs, audit deep links, update SavedStateHandle usage) in Section 7 to ensure parity with existing flows.

---

## 5. Data Flow & Error Handling

### 🔄 Coroutines & Result Pattern

**Current Maturity**: Strong baseline

#### Result Type Design
```kotlin
sealed class Result<out T> {
    data class Success<T>(val data: T) : Result<T>()
    data class Error(val exception: Throwable, val message: String?) : Result<Nothing>()
    object Loading : Result<Nothing>()

    // Helper methods: map, fold, getOrNull, etc.
}
```

#### Error Handling Architecture
```kotlin
sealed interface AppError {
    data class Network(val cause: NetworkException) : AppError
    data class Validation(val fields: Map<String, String>) : AppError
    data class Storage(val reason: String) : AppError
    data object Unauthorized : AppError
    data object Unknown : AppError
}

// Error-to-UI mapping
fun AppError.toUiMessage(): UiErrorMessage { /* ... */ }
```

#### Data Flow Pattern
```
Default:
UI Event → ViewModel → Repository → Flow<Result<T>> → UiState

Complex orchestration only:
UI Event → ViewModel → UseCase → Repository(s) → Flow<Result<T>> → UiState
```

**Guideline**: prefer the default path first. Introduce `UseCase` only when the ViewModel would otherwise own cross-repository orchestration or durable business workflow rules.

#### Runtime Business Flow

```text
App start
  -> SessionManager
  -> DeviceRegistrar
  -> capability sync
  -> JobSubscriptionManager
  -> JobExecutor
  -> CapabilityHandler
  -> ArtifactPipeline
  -> result / audit write-back
```

v1 handler baseline:
- `CameraCaptureHandler`
- `FindContactHandler`
- `ScreenCaptureHandler`

Runtime-specific rules:
- handler 不直接写数据库
- artifact 上传必须走 `ArtifactPipeline`
- 权限真相必须集中在 `PermissionMonitor`
- UI 不直接消费 jobs、不直接上传 artifact、不直接操作 handler

#### Strengths
✅ **Type-Safe Errors**: Sealed interfaces prevent unchecked exceptions
✅ **Offline-First**: Repository coordinates Room + Ktor properly
✅ **Structured Concurrency**: `viewModelScope` with proper cancellation
✅ **Flow Operators**: Comprehensive use of `catch`, `onStart`, `map`, `collectLatest`

#### Current Gaps
❌ **Retry Strategies**: Basic HTTP retries only, no exponential backoff patterns
❌ **Circuit Breakers**: No degraded service or fallback patterns
❌ **Monitoring Integration**: Mentions Crashlytics/Sentry but lacks implementation
❌ **Error Metrics**: No guidance on error rate collection or alerting

---

## 6. Network Layer (Ktor Implementation)

### 🌐 Network Layer Standards

**Current Maturity**: Recommended baseline

#### Ktor Client Configuration
```kotlin
HttpClient(OkHttp) {
    expectSuccess = true
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    install(Auth) { bearer { /* token management */ } }
    install(Logging) { level = LogLevel.ALL }
    defaultRequest { /* headers */ }
    HttpResponseValidator { /* error handling */ }
}
```

#### Strengths
✅ **Modern Stack**: Ktor 3.0+ with OkHttp engine
✅ **Authentication**: Bearer token with refresh flow
✅ **Serialization**: kotlinx.serialization integration
✅ **Error Handling**: Proper exception mapping (4xx, 5xx)
✅ **Interceptors**: Network monitoring and rate limiting

#### Implementation Notes
- **File Upload**: Multipart support documented with progress tracking
- **Compression**: Content encoding (gzip, deflate) enabled
- **HTTP/2**: Protocol optimization mentioned
- **Connection Pooling**: Performance optimization included

#### Planned Additions
1. Add **GraphQL** examples if applicable (Ktor supports Apollo)
2. Include **WebSocket** patterns for real-time features
3. Document **API versioning strategy** (header vs URL)
4. Add **rate limiting client-side** implementation (token bucket)

---

## 7. Testing Strategy

### 🧪 Test Pyramid Implementation

**Current Maturity**: Solid baseline with testing depth gaps

#### Coverage Targets
| Test Type | Target | Tools | Focus |
|-----------|--------|-------|-------|
| **Unit** | ≥80% | JUnit5 + MockK + Turbine | Logic, edge cases |
| **Integration** | ≥70% | Robolectric / Instrumentation | Repository, ViewModel, complex orchestrators |
| **UI** | 100% critical | Compose Testing + Espresso | User journeys |

#### Async Testing Pattern
```kotlin
@OptIn(ExperimentalCoroutinesApi::class)
class SyncItemsUseCaseTest {
    @get:Rule
    val dispatcherRule = MainDispatcherRule()

    @Test
    fun `sync replaces local cache with remote data`() = runTest {
        subject.execute()
        assertThat(localRepository.items()).containsExactlyElementsIn(remoteItems)
    }
}
```

Do not introduce empty `UseCase` classes just to create something unit-testable. Prefer testing the component that actually owns the behavior: `ViewModel`, `Repository`, or a truly complex orchestrator.

#### Strengths
✅ **Test Pyramid**: Proper distribution (80% unit, 70% integration, 100% critical UI)
✅ **Shared Module**: `testing/` module with MainDispatcherRule and Fakes
✅ **CI Integration**: `./gradlew test lint` before PR merge
✅ **Async Testing**: Turbine for Flow testing documented

#### Current Gaps
❌ **Screenshot Testing**: No Paparazzi or Roborazzi guidance
❌ **Performance Testing**: Macrobenchmark mentioned but not integrated
❌ **Mutation Testing**: No coverage quality validation
❌ **Property-Based Testing**: No Kotest property testing examples
❌ **Test Data Management**: Fixture location and factory patterns unclear

#### Planned Additions
1. Add **Screenshot Testing** section with Paparazzi examples
2. Integrate **Macrobenchmark** into CI pipeline for startup/jank metrics
3. Document **Test Fixture Factory** patterns (builders, object mothers)
4. Include **Mutation Testing** with Pitest for coverage quality

---

## 8. Performance Optimization

### ⚡ Optimization Strategy

**Current Maturity**: Strong baseline

#### Startup Performance Targets
- **Cold Start**: <1800ms
- **Hot Start**: <800ms
- **Monitoring**: Macrobenchmark continuous tracking

#### Optimization Techniques Documented

**Application Initialization**
```kotlin
class MyApp : Application() {
    override fun onCreate() {
        initializeCriticalComponents() // Blocking
        CoroutineScope(Dispatchers.IO).launch {
            initializeNonCriticalComponents() // Background
        }
    }
}
```

**Compose Performance**
```kotlin
@Immutable  // Stability optimization
data class Item(val id: String, val title: String)

val processedItems by remember(items) {
    derivedStateOf { items.map { it.copy(title = it.title.uppercase()) } }
}
```

**Network Optimization**
- HTTP/2 protocol support
- Connection pooling (5 connections, 5min keepalive)
- Response compression (gzip, deflate)
- Request retry with exponential backoff

**Database Optimization**
- Covering indexes for queries
- `Flow` with `mapLatest` to reduce recomputation
- DataStore for preferences (vs SharedPreferences)

#### Strengths
✅ **Holistic Approach**: Covers startup, rendering, network, database
✅ **Measurable Targets**: Specific metrics (<1800ms cold start)
✅ **Tool Integration**: Macrobenchmark for continuous tracking

#### Planned Additions
1. Add **Baseline Profiles** generation guide for faster startup
2. Include **R8 optimization** rules for better code shrinking
3. Document **Memory Leak** detection with LeakCanary integration
4. Add **ANR detection** and prevention patterns

---

## 9. Security & Compliance

### 🛡️ Security Implementation

**Current Maturity**: Strong baseline with security expansion needed

#### Security Measures Documented

**Data Security**
- ✅ EncryptedSharedPreferences for tokens
- ✅ Hardware Keystore integration
- ✅ Room database encryption (SQLCipher mentioned)
- ✅ Secure file encryption (AES/GCM)

**Network Security**
- ✅ Certificate Pinning (2+ backup certs)
- ✅ HSTS enforcement
- ✅ API versioning headers (X-Client-Version)
- ✅ Request ID tracking (X-Request-Id)

**Privacy & Compliance**
- ✅ First-launch privacy consent flow
- ✅ Permission usage explanations
- ✅ Data minimization in logs
- ✅ PII removal before upload

#### Current Gaps
❌ **ProGuard Rules**: No obfuscation configuration examples
❌ **Root Detection**: No SafetyNet / Play Integrity guidance
❌ **Penetration Testing**: No security testing workflow
❌ **GDPR Compliance**: Privacy policy integration unclear
❌ **Biometric Auth**: No BiometricPrompt implementation guide

#### Planned Additions
1. Add **ProGuard/R8 rules** for security-sensitive code
2. Include **Play Integrity API** implementation for device verification
3. Document **Biometric authentication** patterns
4. Add **Security testing checklist** (OWASP Mobile Top 10)

---

## 10. Build & Release Process

### 📦 CI/CD Pipeline

**Current Maturity**: Usable baseline, release automation incomplete

#### Version Strategy
- ✅ Semantic versioning (major.minor.patch)
- ✅ Auto-generated versionName/versionCode
- ✅ Changelog generation

#### Build Pipeline
```bash
./gradlew clean test lint assembleRelease \
  -PenableCrashlytics=true \
  -PenableStrictMode=false
```

#### Release Flow
```
Internal Testing → 5% → 25% → 100% (灰度发布)
Monitor: Crash-free rate, key metrics
```

#### Current Gaps
❌ **CI Configuration**: No GitHub Actions / Jenkins examples
❌ **Signing Configuration**: Keystore management unclear
❌ **Firebase App Distribution**: No internal testing setup
❌ **Release Notes**: Automation strategy not documented
❌ **Rollback Process**: Emergency rollback procedure missing

#### Planned Additions
1. Add **GitHub Actions workflow** example with caching
2. Document **Keystore management** (sealed secrets, CI variables)
3. Include **Firebase App Distribution** setup for QA builds
4. Add **Release note generation** from git commits
5. Document **Emergency rollback** procedure with version pinning

---

## 11. Internationalization & Accessibility

### 🌍 i18n & a11y Standards

**Current Maturity**: Needs expansion before strict adoption

#### Internationalization
- ✅ All text in `strings.xml`
- ✅ No hardcoded strings
- ✅ Plurals and stringArray support
- ✅ RTL layout support (`android:supportsRtl="true"`)

#### Accessibility
- ✅ `contentDescription` for interactive elements
- ✅ WCAG AA contrast ratio (≥4.5:1)
- ✅ Minimum touch target 48dp
- ✅ TalkBack compatibility

#### Current Gaps
❌ **Limited Examples**: Section 15 is only 15 lines (shortest section)
❌ **Compose Semantics**: No detailed `Modifier.semantics {}` examples
❌ **Translation Workflow**: No Crowdin/Lokalise integration
❌ **Date/Number Formatting**: No locale-aware formatting guide
❌ **Accessibility Testing**: No automated a11y testing (Accessibility Scanner)

#### Planned Additions
1. **Expand Section 15** with comprehensive Compose semantics examples
2. Add **Translation workflow** with translation service integration
3. Include **Locale-aware formatting** (dates, numbers, currencies)
4. Document **Accessibility testing** with Espresso accessibility checks
5. Add **Screen reader testing** checklist and best practices

---

## Adoption Guidance

### Adoption Level: Runtime-first baseline

**Production Readiness**: ✅ **Ready for Sensact Android v1 runtime**

This specification is **production-ready as the baseline for Sensact Android v1**. It should be used to build the runtime business backbone first, then extend into media and advanced capabilities.

### Suitable For:
✅ Android runtime login and device registration
✅ Capability sync and job execution
✅ Camera / contacts / screenshot one-shot handlers
✅ Existing WebRTC feature and future media expansion

### Requires Enhancement For:
⚠️ Full runtime modularization into `runtime-*`
⚠️ v2 realtime media orchestration
⚠️ v3 action and stream inference
⚠️ richer observability and CI/CD automation

### Technical Debt Considerations

**Strengths:**
- Clear architectural boundaries prevent common technical debt
- Version management strategy enables safe upgrades
- Testing pyramid ensures quality gates
- Performance targets prevent regression

**Risks:**
- Insufficient observability may delay incident detection
- Limited resilience patterns may impact availability
- Sparse accessibility guidance may cause compliance issues
- Missing CI/CD details may slow deployment automation

---
