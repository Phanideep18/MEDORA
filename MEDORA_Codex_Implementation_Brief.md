# MEDORA — Codex Implementation Brief

**Project:** MEDORA — Medication Adherence & Care Companion  
**Platform:** Android, Java + XML Views  
**Primary design reference:** [MEDORA Figma file](https://www.figma.com/design/3vh5fpoTXOCW5z2xwGobQn)  
**Specification:** `MEDORA_Software_Requirements_Specification.docx`

## Mission

Build MEDORA as a calm, trustworthy, extremely easy-to-use medication routine companion. It must work for a first-time smartphone user, including an older adult with reduced vision, reduced dexterity, or limited confidence using a phone. The main task—understanding the next scheduled medicine and recording what happened—must be obvious without training.

Do not make the app look like a generic hospital portal. Use the supplied Figma file as the design source of truth. Preserve the existing Android project and working logic.

## Non-negotiable working rules

1. **Inspect before editing.** Map the existing project: Gradle files, min/target SDK, manifest, activities, navigation, XML layouts, drawables, themes, dependencies, data models, repositories, notification implementation, and Firebase/Room setup. Identify what already works. Do not overwrite or rebuild the project blindly.
2. **Figma MCP is mandatory for UI work.** Before implementing or materially changing any screen, confirm that the Figma plugin/MCP server is connected in Codex. Open the exact MEDORA file and inspect the actual frame structure, variables, typography, spacing, components, and screenshots using the available Figma MCP tools. Do not code screens from this text brief alone while Figma access is available. Do not claim inspection if a tool call failed. If the server is missing, give the developer the setup steps below and continue only with non-UI work until access is restored.
3. **MagicPath is optional, never a dependency.** It may be used for quick alternative visual exploration only if its Codex integration is genuinely available and its credits permit it. Figma remains the single design source of truth. Do not build a separate React/website prototype and do not port generated React into this Java/XML app.
4. **Keep Java + XML Views.** Do not migrate the project to Jetpack Compose. Use the project's current architecture and compatible Android UI components. Add only dependencies that are necessary and compatible with its SDK/build setup.
5. **Build in small vertical slices.** Implement one flow end-to-end, build it, run it, inspect it, then continue. Never create decorative mock screens whose controls do nothing.
6. **Use the Android toolchain.** Run the Gradle build, install/run on an emulator or connected device where available, capture screenshots, inspect layout bounds/overflows (Layout Inspector where available), and rerun after fixes. Use Android Accessibility Scanner, TalkBack, and Switch Access checks where available.
7. **Be honest about validation.** Distinguish automated checks completed from manual checks the developer still needs to perform. Never say the app is accessible or fully tested just because it compiles.


## Mandatory design-to-Android workflow (Codex must follow)

This section is a delivery requirement. The UI is not accepted merely because XML compiles or resembles a generic Material template.

### A. Confirm the design tools inside Codex

1. Check that the **Figma plugin / Figma MCP server** is connected in the Codex session and that its tools are callable. The Figma integration is the required design bridge; a Figma connection in another app/session does not prove it is connected in Codex.
2. If using the Codex desktop app and Figma is missing: open **Plugins** in the upper-left → click **+** next to Figma → **Install Figma** → authorize access. Then verify the plugin shows as connected.
3. If using Codex CLI, configure the remote MCP server with:

   ```bash
   codex mcp add figma --url https://mcp.figma.com/mcp
   ```

   Sign in to Figma when prompted. The CLI server setup does not itself install Figma skills; install/use the Figma-provided `figma-use` and `figma-generate-design` skills if supported in that environment.
4. If setup cannot be completed, report the exact blocker and do not pretend that Figma was inspected. Backend, data, and non-visual work may continue, but pause final screen implementation until the design reference can be inspected or the developer explicitly approves the documented fallback.

### B. Inspect these exact Figma references before coding

- File: https://www.figma.com/design/3vh5fpoTXOCW5z2xwGobQn
- `01 · Home Dashboard` — frame/node `1:19`
- `02 · Medicines` — frame/node `1:92`
- `03 · Insights` — frame/node `1:169`
- `00 · MEDORA Design System` — frame/node `1:239`

Use the Figma MCP tools available in the Codex environment, such as `get_metadata`, `get_design_context`, `get_screenshot`, variable/style inspection, and Code Connect mapping where available. Inspect the three screens and foundations board; do not inspect only the top-level file. Use `figma-use` for structured Figma interaction and `figma-generate-design` for composed screen work when those skills are available. The selected design frames are an initial visual direction, not permission to copy their sample metrics or medicine data into production.

Before implementing a screen, create a short design-to-code mapping in your work notes:

- Frame and section hierarchy
- Color tokens and semantic status colors
- Font family, type scale, and line heights
- Page margins, section spacing, card/control radii
- Reusable components (top bar, bottom navigation, medication row/card, status chip, primary action, form field, confirmation state)
- Expected small-screen, large-text, and screen-reader behaviour

If the Figma layout conflicts with accessibility requirements in this SRS, **accessibility wins**. Preserve the design language while enlarging targets, increasing text, simplifying content, and improving focus order.

### C. Build a reusable native Android design system

Implement the design in the existing Java + XML Views project. Do not substitute a WebView, a React app, a screenshot, a flattened image, or static mock screens for the native UI.

Create or reuse shared resources/components for:

- `colors.xml`, `dimens.xml`, `strings.xml`, `themes.xml` and reusable text/button/input styles
- Consistent typography and scalable `sp` sizes
- Shared page containers, section headers, cards, medication rows, status labels, form controls, dialogs/bottom sheets and bottom navigation
- Android vector drawables or a consistent vector icon set; avoid emoji as interface icons
- Clear loading, empty, error, offline, saved, and permission-denied states

Use the project's existing compatible Material Components for Views if present. If they are absent, inspect SDK/Gradle compatibility before adding a dependency; do not introduce a dependency upgrade that destabilizes the build. Keep all interactive states and displayed values bound to the real repository/model data. Do not hardcode demo values such as 86% or example medication names into real-user screens.

### D. Required screenshot → compare → refine loop

For each P0 screen and each shared component:

1. Implement the first native XML/Java version against the Figma design context.
2. Build and launch it on an Android emulator/device.
3. Capture an actual emulator screenshot (for example via Android Studio or `adb`) at a common phone viewport. Inspect it beside the Figma reference.
4. Check alignment, spacing, text wrapping, hierarchy, touch target bounds, contrast, clipping, scrolling, system insets, and navigation consistency. Use Android Studio Layout Inspector to inspect view bounds/hierarchy when available.
5. Make targeted fixes in XML/styles/drawables/Java; do not patch visual problems with a full-screen raster overlay.
6. Rebuild and capture a fresh screenshot after each meaningful visual-fix batch. Keep a before/after record for the main Home → Record Dose flow.
7. Repeat until the screen passes the visual and accessibility gates below. Do not mark it complete on the basis of a successful build alone.

At minimum, inspect Home, Medicines, Add/Edit Medicine, Dose Recording, and History. Also inspect Insights if it is included in the build. Check a small phone viewport, normal font scale, enlarged font scale (at least 1.3× and 1.5×), and the largest supported font scale available in the test device. Verify scrolling rather than clipping.

### E. Senior-friendly quality gate

- Keep a minimum 48dp × 48dp target for every interactive control; prefer 56–64dp for primary actions and important navigation.
- Use the larger text targets in this brief: body 18sp by default and secondary/form text preferably 16sp. Allow Android font scaling; do not lock text sizes in pixels.
- Maintain at least 4.5:1 contrast for normal text and 3:1 for meaningful non-text controls. Pair status color with explicit status wording.
- Every key task must be possible with ordinary taps and visible labels. Do not make swipe, drag, long-press, pinch, or precision gestures the only way to complete an action.
- Test TalkBack reading order, focus, control names, state announcements, and confirmation feedback. Test Switch Access or document clearly if unavailable. Voice Access can be checked where available.
- Respect system font/display scaling and reduced-animation preferences where supported. Use short, restrained transitions only; never make an animation delay a medicine action or obscure the current state.
- Provide a clear, persistent way to return Home, go Back, get Help, and recover from mistakes. Avoid surprise dialogs and time-pressure patterns.

### F. Do not stop at visual polish

The Home → next scheduled medicine → Taken / Did not take / Remind me later → confirmation → History flow must work end-to-end with persisted data. A beautiful but non-functional screen fails. A functional screen that is hard for an older adult to understand also fails.

MagicPath may support optional concept exploration, but it is not a substitute for Figma inspection, native Android implementation, emulator screenshots, or accessibility testing. Current MagicPath workspace credits may be unavailable; do not let that block implementation.

## Design direction

Use the Figma MEDORA screens: Home Dashboard, Medicines, Insights, and the Foundations board. The design language is:

- Deep teal `#123B38` / teal `#2E6F64` for primary actions and navigation.
- Muted sage `#DCECE3`, warm off-white canvas `#F7F8F3`, white surfaces, soft amber for attention, and restrained red only for genuine warnings.
- Manrope where available; otherwise use the font already established by the Android project. Use Android `sp` for text and `dp` for layout/touch dimensions.
- Spacious layouts, restrained shadows, clear alignment, few surfaces, strong text hierarchy, simple line icons, no emoji UI, and no icon-only navigation.
- One screen = one primary task. Prefer direct labels such as “Mark as taken”, “Remind me later”, and “Add a medicine”. Avoid technical or clinical jargon.

## Senior-friendly interaction requirements

- Minimum **48dp × 48dp** hit area for every interactive element; target **56–64dp** for primary actions and important navigation where layout allows.
- Default body text **18sp**; form labels and secondary text preferably **16sp**; never use tiny low-contrast captions. Provide scalable text using `sp`, test the largest supported system font scale, and ensure content scrolls/reflows instead of clipping.
- High contrast: normal text target at least **4.5:1**; meaningful non-text controls/icons target at least **3:1** against adjacent surfaces. Never communicate a status using color alone—always include a text label and, where useful, an icon/shape.
- Persistent bottom navigation with text labels, four or fewer primary destinations. Avoid hidden navigation, nested menus, gesture-only interactions, tiny close icons, and swipe-only actions.
- Avoid time pressure, surprise dialogs, auto-advancing screens, dense tables, tiny charts, and ambiguous icons. Use plain language and consistent placement.
- Every input has a visible label, example/hint where helpful, clear validation, and an obvious way to correct mistakes. Do not make placeholders the only labels.
- Confirm destructive actions. Provide Undo for reversible actions where practical. Never silently discard a user's medicine or dose record.
- Support TalkBack with meaningful labels, logical focus order, headings, useful state announcements, and decorative images/icons excluded from the accessibility tree. Group related content where it reduces noise, but keep each action independently discoverable.
- Support Switch Access and Voice Access by ensuring controls are focusable and all essential tasks can be completed without swiping or precise gestures. Voice control is optional; touch must remain fully usable.
- Provide an optional “Simple view” that reduces dashboard density and hides secondary statistics, without hiding essential medication actions. Do not make the core app depend on enabling this mode.
- Add a clear Help / “Ask a family member” entry point. Caregiver sharing must be permission-based and read-only in the MVP.

## Required MVP flows (implement end-to-end)

1. **First launch:** explain the app in plain language; let the user choose readable text size; request notification permission only with a clear explanation; provide a short optional guided tour. Never require sign-up before allowing a local demo if project scope permits.
2. **Home:** show “Today”, next scheduled medicine, a prominent action for the next due dose, and a short today progress summary. Display “Reported-taking rate among recorded outcomes”, recording coverage, and Taken / Did not take / Not recorded counts. Make unconfirmed doses clearly visible. No more than one primary action should dominate the first viewport.
3. **Add medicine:** plain-language form for medicine name, prescribed strength/dose text, schedule frequency/time(s), start/end dates if applicable, and optional stock. The user enters information from their own prescription/clinician instructions. The app must not infer or recommend a dose.
4. **Medicine list/details:** simple searchable list; clear medicine name and schedule; edit/pause/archive actions with explicit labels. Use a confirmation for destructive removal.
5. **Dose record:** large, separated actions “Taken”, “Did not take”, and “Remind me later”. Show which medicine and scheduled time are being recorded. Confirm the result in plain language. A reminder snooze must not create a taken or missed record.
6. **History:** chronological records with readable dates and explicit statuses: Taken, Marked not taken, or Not recorded. Filters are optional and should not be necessary to find today's status.
7. **Insights:** show weekly and monthly dose-record summaries with a text explanation and a simple, accessible chart or a chart plus equivalent textual summary. Use the same reported-taking rate and recording-coverage calculations as Home; identify unconfirmed records separately. Show comparisons only when periods have equal durations, matching eligibility rules, and eligible due occurrences in both periods. Comparisons must use neutral descriptive language only; do not praise or criticize performance. Do not apply a numeric coverage cutoff. If either period has no recorded outcomes, show the required no-outcomes state for its reported-taking rate.
8. **Stock/refill:** show approximate remaining quantity only when the user has entered a starting quantity and the app's schedule calculation is reliable. Provide “Review stock”/“Refill reminder”; do not imply a pharmacy order.

## Data and safety rules

- Track **prescribed schedules as entered by the user**, not as interpreted by the app.
- Dose statuses: `TAKEN` (the user reports taking the scheduled dose), `MARKED_NOT_TAKEN` (the user explicitly reports not taking it), and `UNCONFIRMED` (no outcome is recorded). Snoozing is reminder state only and never changes a dose outcome.
- Never automatically label an unconfirmed dose as “missed” merely because the user did not tap the app. It remains “Not recorded” unless the user explicitly records otherwise.
- Reported-taking rate = `TAKEN / (TAKEN + MARKED_NOT_TAKEN) × 100`; label it exactly “Reported-taking rate among recorded outcomes”. Recording coverage = `(TAKEN + MARKED_NOT_TAKEN) / total eligible due occurrences × 100`. Show both metrics and all three status counts. Never present either metric as verified ingestion or verified adherence.
- If there are no recorded outcomes, show “No outcomes recorded yet” instead of 0%. Future doses are excluded. Include only eligible occurrences whose scheduled time falls within the reporting period and has passed. Unconfirmed occurrences remain unknown after their scheduled time. If no doses were due in the period, show that state without calculating coverage.
- Keep both `scheduledAt` and `recordedAt` for retrospective reports. Prevent duplicate outcomes per scheduled occurrence, and never rewrite historical outcomes when a schedule is edited. Use the example 60 Taken, 10 Marked not taken, and 30 Unconfirmed out of 100 due: reported-taking rate 85.7%, recording coverage 70%, unconfirmed 30.
- Caregiver weekly summaries use the same two metrics and three counts. Share the weekly summary only by default, after explicit review and consent.
- Do not give advice about taking a missed dose, changing dose/time, interactions, side effects, diagnosis, or treatment. For medical questions, direct the user to their clinician/pharmacist or the instructions they were given.
- Do not invent demo metrics as if they are real user history. Label seeded/sample data clearly.
- Persist records reliably. Prevent duplicate records for the same medication + scheduled occurrence. Handle time zones, daylight-saving changes, device reboot, app updates, notification permissions, and offline use gracefully.
- Store only necessary personal data. Keep caregiver access opt-in, revocable, and read-only. Do not expose prescription details by default.

## Engineering architecture

Retain the architecture already present if it is sound. Otherwise use a simple separation:

- `ui/` — Activities, Fragments, adapters, dialogs, view binding/helpers.
- `data/model/` — Medication, ScheduledDose, DoseRecord, UserPreferences.
- `data/local/` — Room entities/DAO/database if local persistence is not already implemented.
- `data/repository/` — repository boundary; UI should not query databases directly.
- `reminders/` — scheduler, receiver, notification channel/helper, permission handling.
- `domain/` — schedule generation, dose outcome transitions, reported-taking-rate and recording-coverage calculations, and validation rules.
- `util/` — date/time formatting, accessibility helpers, input validation.

Prefer local-first operation. If Firebase/Firestore is already integrated and working, preserve it behind repositories and do not break it. Do not add cloud sync/caregiver identity linking before the core local medication and dose flows work.

## Required screens and navigation

- Home
- Medicines
- Insights
- Profile / Help (caregiver entry lives here unless an existing flow suggests a better location)

Additional detail screens: Add/Edit Medicine, Medicine Details, Dose Confirmation, Dose History, Stock/Refill, Caregiver Overview. Keep back navigation predictable and ensure dialogs/sheets have large close/cancel controls.

## Test and acceptance gate

Before calling a screen complete:

1. Build the app and launch the screen on an emulator/device.
2. Capture a screenshot at a common phone size and inspect it for clipping, overlap, scroll behavior, layout stability, and consistency with Figma.
3. Test at least the normal font scale and a large font scale; verify no text truncation or inaccessible controls.
4. Test TalkBack traversal and announcements on every core flow. Ensure the focus order follows the visual order and actions announce outcome/state.
5. Run Accessibility Scanner and address actionable findings, especially undersized touch targets, missing labels, and contrast.
6. Test touch-only completion of every required flow; no gesture should be required.
7. Test notification denial, app restart, offline use, invalid form input, empty states, duplicate taps, and repeated dose actions.
8. Add/execute UI tests for the highest-risk paths: add medicine, record dose, edit/pause medicine, and see history update.
9. Unit-test the supplied 60/10/30 example (85.7% reported-taking rate, 70% recording coverage), no recorded outcomes, all-unconfirmed periods, future doses, retrospective records retaining scheduled/recorded timestamps, days with no due doses, duplicate occurrences, and schedule edits preserving historical outcomes.
10. Rebuild after the final change. Provide a short test report with passed checks, failed checks, and manual checks still outstanding.

## Delivery order

**P0:** project inspection, theme/design system, navigation shell, home, medicine CRUD, dose tracking, local persistence, reminders, history, accessibility foundations.  
**P1:** insights, stock/refill, simple view, caregiver read-only view, weekly shareable summary.  
**P2:** cloud backup/sync, prescription image attachment, PDF export, advanced analytics.  

Do not start P1/P2 while a P0 screen is still broken. The app's quality is judged by a few flawless flows, not by the number of menu items.

## Final instruction to Codex

Start by reporting the current project structure and what is already implemented. First verify that Figma MCP is connected in this Codex session. Then inspect the exact MEDORA Figma file and the four named frames above using the Figma tools/skills available to you. Map the actual design tokens, typography, component hierarchy, spacing, and layout into a reusable native Android Java/XML design system. Before declaring any screen finished, implement it, run it on an emulator/device, capture a real screenshot, compare it against the Figma frame, inspect it with Layout Inspector where available, and refine it. Run TalkBack, large-text, Accessibility Scanner, and Switch Access checks where available. Proceed with the smallest safe P0 implementation slice, starting with the Home → Record Dose flow. Do not ask me to repeat information already present in this brief. If Figma MCP is not connected, give the exact setup steps and pause final UI implementation; non-UI work may continue. If any other tool/check is unavailable, state exactly which one and never fabricate tool use or test results.
