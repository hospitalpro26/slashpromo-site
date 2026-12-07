import assert from 'node:assert/strict';
import {readFileSync,existsSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const app=read('android/app/build.gradle');
const manifest=read('android/app/src/main/AndroidManifest.xml');
const strings=read('android/app/src/main/res/values/strings.xml');
const workflow=read('.github/workflows/android-debug-apk.yml');
assert(app.includes("applicationId 'com.slashpromo.app'"));
assert(app.includes("applicationIdSuffix '.debug'"));
assert(!app.includes('androidbrowserhelper'));
assert(manifest.includes('android:name="android.permission.INTERNET"'));
assert(manifest.includes('android:allowBackup="false"'));
assert(manifest.includes('android:usesCleartextTraffic="false"'));
assert(!manifest.includes('android:host='));
assert(!manifest.includes('android.intent.category.BROWSABLE'));
assert(manifest.includes('android:name=".MainActivity"'));
const activity=read('android/app/src/main/java/com/slashpromo/app/MainActivity.java');
assert(!activity.includes("WebView"));
assert(!activity.includes('addJavascriptInterface'));
assert(!manifest.includes('android.permission.ACCESS_FINE_LOCATION'));
assert(!manifest.includes('android.permission.CAMERA'));
assert(manifest.includes('android.permission.POST_NOTIFICATIONS'));
assert(!strings.includes('https://'));
assert(workflow.includes('assembleDebug'));
assert(!workflow.includes('assembleRelease')&&!workflow.includes('bundleRelease'));
assert(existsSync(new URL('../android/app/src/main/res/drawable/ic_launcher.xml',import.meta.url)));
console.log('PASS Android native project structural and privacy tests');

const directory=read("android/app/src/main/java/com/slashpromo/app/DirectoryActivity.java");
assert(manifest.includes('android:name=".DirectoryActivity"'));
assert.equal((manifest.match(/android.intent.category.LAUNCHER/g)||[]).length,1);
assert(!directory.includes("https://"));
assert(!directory.includes("fetchDirectory"));
assert(manifest.includes('android:name=".LibraryActivity" android:exported="true"'));
assert(Number(app.match(/versionCode\s+(\d+)/)?.[1]) >= 3);
console.log("PASS dedicated mobile home and directory structure");

const updater=read("android/app/src/main/java/com/slashpromo/app/UpdateActivity.java");
const automaticUpdater=read("android/app/src/main/java/com/slashpromo/app/AutomaticUpdateService.java");
assert.match(manifest, /android:name="\.AutomaticUpdateService" android:permission="android.permission.BIND_JOB_SERVICE"/);
assert(updater.includes("requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}"));
assert(updater.indexOf("AutomaticUpdateService.configure(this, enabled)") < updater.indexOf("requestPermissions("));
assert(automaticUpdater.includes('getBoolean("enabled", false)'));
assert(automaticUpdater.includes("NetworkCapabilities.TRANSPORT_WIFI"));
const provider=read("android/app/src/main/java/com/slashpromo/app/UpdateProvider.java");
const releaseWorkflow=read(".github/workflows/android-release-candidate.yml");
for(const marker of ["Arrays.equals(signers(current),signers(next))","Checksum mismatch","code(next)<=code(current)","setInstanceFollowRedirects(false)","FLAG_GRANT_READ_URI_PERMISSION"])assert(updater.includes(marker),marker);
assert(manifest.includes('android:name=".UpdateProvider"'));
assert(manifest.includes('android:grantUriPermissions="true"'));
assert(provider.includes("ParcelFileDescriptor.MODE_READ_ONLY"));
assert(releaseWorkflow.includes("inputs.publish_update == true"));
assert.equal((releaseWorkflow.match(/environment: android-release/g)||[]).length,1);
assert(releaseWorkflow.includes("github.event_name == 'push' || inputs.publish_update == true"));
assert(releaseWorkflow.indexOf("Sign and verify candidate") < releaseWorkflow.indexOf("Publish signed APK only"));
assert(releaseWorkflow.includes("paths: ['android/app/build.gradle']"));
assert(releaseWorkflow.includes("default: false"));
console.log("PASS signed update structural safeguards");

const transfer=read("android/app/src/main/java/com/slashpromo/app/StudyTransfer.java");
for(const marker of ["setPersisted(true)","setUserInitiated(true)","setNotification(","getPendingJob(","jobFinished(job,again)"])assert(transfer.includes(marker),marker);
for(const marker of ["StudyTransfer.enqueue(","Verifying saved update","Signing certificate mismatch","safeError(e)","setOnApplyWindowInsetsListener","url=null;digest=null;remoteCode=0"])assert(updater.includes(marker),marker);
console.log("PASS updater diagnostic structural checks");

const library=read("android/app/src/main/java/com/slashpromo/app/LibraryActivity.java");
const dashboard=read("android/app/src/main/java/com/slashpromo/app/HomeDashboard.java");
for(const marker of ["getNoBackupFilesDir()","ScreenshotPolicy.apply","staging.renameTo(volume)","Resume reading","toggleBookmark","goToPage(total)","study.night","volume-","selectedBook"])assert(library.includes(marker),marker);
assert(!library.includes("oldBook.delete()"));
console.log("PASS private study library structural safeguards");

for(const marker of ["getDocumentOutline()","findDestinationPage(doc)","getFirstChild()","☰ Chapters","Find chapter","chapterCache.get(id)","page(target)"])assert(library.includes(marker),marker);
console.log("PASS offline chapter navigation structural checks");

for(const marker of ['pageKey("highlights",currentPage)',"transform.invert(inverse)","saveHighlights()","studyNote(number)","savedNotes","rememberPage(number)","SYSTEM_UI_FLAG_IMMERSIVE_STICKY","Exit full screen","Main chapters only","activeChapter(all,currentPage)"])assert(library.includes(marker),marker);
assert.match(app,/versionName '\d+\.\d+\.\d+'/);
assert(Number(app.match(/versionCode\s+(\d+)/)?.[1]) >= 21);
console.log("PASS Smart Study Reader structural safeguards");

for(const marker of ["private void revisionHub()","Search saved notes or page number","All saved pages","key(\"highlights.\")","this::revisionHub"])assert(library.includes(marker),marker);
console.log("PASS revision centre structural checks");

for(const marker of ["No saved revision pages yet","No matching revision pages","pages.removeIf(p->p<0)"])assert(library.includes(marker),marker);
console.log("PASS revision centre stability structural checks");

for(const marker of ["setPageLimit(50)","SCANNER_MODE_FULL","getStartScanIntent(this)","scanned.getPdf().getUri()","recognizePage(pending,p-1,recognizer)","ocrFailures++","Image-only PDF","Rename selected book","final File source=book","Last reading position"])assert(library.includes(marker),marker);
assert(app.includes("com.google.mlkit:text-recognition:16.0.1"));
assert(app.includes("play-services-mlkit-document-scanner:16.0.0"));
console.log("PASS cumulative reader and local scanner structural checks");

for(const marker of ['"Import PDF"','"Scan book"','"My library"','"Read & search"','"Revision"',"private void booksMenu()","private void readingMenu()","private void revisionMenu()"])assert(library.includes(marker),marker);
console.log("PASS separate library menu structural checks");

for(const marker of ["availableBooks()","Uploaded books: ","Active book: ","Select book for search","Select book for revision","getDocumentInformation().getTitle()","Change active book","indexed pages • "])assert(library.includes(marker),marker);
console.log("PASS library inventory and explicit active book selection checks");

for(const marker of ["AI Medical Study Assistant","Find supporting book excerpts","cb.setChecked(false)","allowed.size()<4","Exact text to be sent:","if(!consent.isChecked())","x-goog-api-key","keyInput.setText","maxOutputTokens","setInstanceFollowRedirects(false)","Verify PDF page","No automatic retry"])assert(library.includes(marker),marker);
console.log("PASS AI study assistant consent and request structural checks");

assert(!library.includes("Back to Slashpromo Home"));
assert(library.includes('"Updates"') && library.includes("UpdateActivity.class"));
for(const source of [library,directory,activity,strings,manifest])assert(!source.includes("https://slashpromo.com"));
console.log("PASS standalone medical study app navigation");
const releaseFeed=read("android/app/src/main/java/com/slashpromo/app/ReleaseFeed.java");
assert(releaseFeed.includes("/releases/latest/download/slashview-update.json"));
assert(updater.includes("ReleaseFeed.latest(UpdateActivity::readRelease)"));
assert(releaseWorkflow.indexOf("Sign and verify candidate") < releaseWorkflow.indexOf("python scripts/make-android-update-feed.py"));
assert(releaseWorkflow.includes('candidate/slashpromo-release.apk candidate/slashview-update.json --target'));
console.log("PASS API-independent Android release feed wiring");

assert(strings.includes(">Slashview<"));
assert(dashboard.includes("R.drawable.ic_launcher"));
assert(updater.includes("Slashview • App updates"));

for(const marker of ["private void smartLibrary()","private void readerSettings(int number)","reader.systemBrightness","reader.vertical","reader.theme","lastOpened","readerTotal","favourite","Set subject folder","applyReaderBrightness(false)"])assert(library.includes(marker),marker);
console.log("PASS smart library and reader settings structural checks");

assert(library.includes("new HomeDashboard(this)"));
assert(dashboard.includes("setFillViewport(true)"));

assert(!library.includes("ocrPages<100"),"OCR must cover all image-only pages");

assert(library.includes("readerSearchChoices(number)") && library.includes("This book") && library.includes("All downloaded books & saved notes"),"Reader toolbar offers book and universal search");
assert(library.includes("Return to PDF page"),"Return to reading position");

assert(library.includes("onlineAccount.promptSeen")&&library.includes("Register with Google")&&/setNegativeButton\("Later",\s*null\)/.test(library),"Optional Google onboarding");
assert(library.includes("Save local profile"),"Local account profile");
assert(library.includes("Online registration pending"),"Explicit offline account status");

assert(library.includes('"Online account"'));
assert(read("android/app/src/main/java/com/slashpromo/app/AccountClient.java").includes("ENABLED = true"));

for(const marker of ["applySafeArea(body)","applySafeArea(sc)","WindowInsets.Type.systemBars()"])assert(library.includes(marker),marker);
assert.match(library, /applySafeArea\(\w+\.root\)/);

assert(library.includes("checkUpdateNotice()"));assert(library.includes("Slashview update available"));

// Phase 1: verified installer permission continuation.
for(const marker of ['pendingInstall=apk','awaitingPermission=true','if(busy||awaitingPermission)return','if (busy || awaitingPermission || url == null) return','protected void onResume()','apk.isFile()','j.optBoolean("draft")||j.optBoolean("prerelease")'])assert(updater.includes(marker),marker);
assert(updater.indexOf('Checksum mismatch")') < updater.indexOf('install(apk);'));
console.log("PASS update permission continuation structural checks");

const backup=read("android/app/src/main/java/com/slashpromo/app/StudyBackup.java");
for(const marker of ["PBKDF2WithHmacSHA256","AES/GCM/NoPadding","600000","emit(0)","Trailing backup data","emptyLibrary(root,prefs)","Unexpected archive entry","Restore conflict","Arrays.fill(key"])assert(backup.includes(marker),marker);
for(const marker of ["Private backup & restore","StudyBackup.exportTo","StudyBackup.restore","BACKUP_EXPORT","BACKUP_RESTORE","ACTION_CREATE_DOCUMENT"])assert(library.includes(marker),marker);
assert(!backup.includes("localAccount."));
console.log("PASS encrypted study backup structural checks");

for(const marker of ["private void pageNavigator","Quick page navigation","slider.setMax(total-1)","Enter page number","annotationMenu(highlight)","underlining","Reading mode","saveHighlights()"])assert(library.includes(marker),marker);
console.log("PASS reader navigation and annotation structural checks");

for(const marker of ["Freehand pen","saveInk()","pageThumbnails","Browse page thumbnails"])assert(library.includes(marker),marker);

await import('./test-long-case-source-questions.mjs');
await import('./test-long-case-expansion.mjs');

const examIndex = read("android/app/src/main/java/com/slashpromo/app/ExamMenuView.java");
assert(!examIndex.includes('section(R.drawable.exam_clinical, "FCPS-II Clinical"'),"Deprecated clinical tile must not appear on Exam");
assert(examIndex.includes('Short Cases in Clinical Medicine') && examIndex.includes('Diagnostic Criteria') && examIndex.includes('Hepatology'),"Preserve other Exam entries");
assert(library.includes('private void clinicalMenu()') && library.includes('private void longCasesMenu()'),"Existing clinical study material is retained");
console.log("PASS Exam menu clinical tile removal without content deletion");

const oxford=read("android/app/src/main/java/com/slashpromo/app/OxfordClinicalActivity.java")+read("android/app/src/main/java/com/slashpromo/app/BookApprovalActivity.java");
const oxfordIndex=read("android/app/src/main/java/com/slashpromo/app/OxfordClinicalIndex.java");
const oxfordPdf=read("android/app/src/main/java/com/slashpromo/app/OxfordClinicalPdf.java");
assert(manifest.includes('android:name=".OxfordClinicalActivity" android:exported="false"'));
assert(manifest.includes('android:name=".OxfordClinicalOwnerActivity" android:exported="false"'));
assert(library.includes("OxfordClinicalActivity.class"));
assert(read("android/app/src/main/java/com/slashpromo/app/OwnerCentreActivity.java").includes("OxfordClinicalOwnerActivity.class"));
assert(read("android/app/src/main/java/com/slashpromo/app/AccountClient.java").includes("new OxfordClinicalOffline(context,this).revoke()"));
for(const marker of ["ACTION_OPEN_DOCUMENT","getNoBackupFilesDir()","OxfordClinicalPdf.verify(stage)","Os.rename(pending.getPath(), target.getPath())","Reveal answer","showStudyCards","Search entire PDF text","canRead(version)","cachedAccount(token)"])assert(oxford.includes(marker),marker);
assert(!oxford.includes("https://")&&!oxfordPdf.includes("https://"));
assert(oxfordIndex.includes("TOPIC_COUNT=585")&&oxfordIndex.includes("PDF_PAGES=888"));
console.log("PASS Oxford independent approval, private offline reader, and full-edition index structural checks");

const oxfordRegions = JSON.parse(read("android/app/src/main/res/raw/oxford_study_index.json"));
const chapterRows = [...oxfordIndex.matchAll(/new Chapter\("[^"]+",(\d+),(\d+),R\.drawable\.\w+,"([^"]+)"\)/g)];
assert.equal(chapterRows.length, 23);
const navigationOnly = new Set(["Medicine and...", "Special populations", "Alphabetical index"]);
const ownersByPage = new Map();
let studyTopics = 0;
for (const [c, [, start, end, entries]] of chapterRows.entries()) {
    for (const [t, item] of entries.split("|").entries()) {
        const name = item.slice(item.indexOf(":") + 1);
        const key = c + "-" + t;
        if (navigationOnly.has(name)) {
            assert.equal(oxfordRegions[key], undefined);
            continue;
        }
        const regions = oxfordRegions[key];
        assert(regions?.length > 0, name);
        for (const [page, top, bottom, label, visual] of regions) {
            assert(page >= Number(start) && page <= Number(end) && top >= 33 && top < bottom && bottom <= 516, name);
            assert(label.length && (visual === 0 || visual === 1), name);
            const earlier = ownersByPage.get(page) ?? [];
            assert(!earlier.some(([a, b]) => a < bottom && top < b), "Overlapping study sections on p. " + page);
            earlier.push([top, bottom]);
            ownersByPage.set(page, earlier);
        }
        studyTopics++;
    }
}
assert.equal(studyTopics, Object.keys(oxfordRegions).length);
assert.equal(studyTopics, 582);
assert(oxfordRegions["5-15"].every(([p, y, bottom]) => p === 262 && y >= 177 && bottom <= 375));
assert(oxfordRegions["14-8"].every(([p, , bottom]) => p === 687 && bottom <= 292));
console.log("PASS Oxford topic study coverage and non-overlapping shared-page answers");

await import('./test-smart-monitor.mjs');
