/* 无界鼠标 · 设置界面 Web 版
   与 C# 宿主的通信：window.chrome.webview.postMessage({op,id,payload})
   回包 {type:"reply", id, ok, data|error}；推送 {type:"push", event, data}。
   界面全部由这里渲染；语言切换 = 改偏好后整页重载（与旧 WinForms 重建一致）。 */

"use strict";

/* ---------------- 桥 ---------------- */

let seq = 1;
const pending = new Map();

// timeoutMs 传 0 表示不设超时：导入主题要先弹系统选择框，用户挑文件可能远超 5 秒。
function bridgeCall(op, payload, timeoutMs = 5000) {
  return new Promise((resolve, reject) => {
    if (!window.chrome || !window.chrome.webview) {
      reject(new Error("此页面需要在无界鼠标宿主窗口中打开。"));
      return;
    }

    const id = seq++;
    pending.set(id, { resolve, reject });
    // 回包诊断（临时）：5 秒没收到 reply 就标记到版本标签，定位桥断在哪。
    if (timeoutMs > 0) {
      setTimeout(() => {
        if (pending.has(id)) {
          pending.delete(id);
          const label = document.getElementById("versionLabel");
          if (label) { label.textContent = "bridge 超时: " + op + " #" + id; }
          reject(new Error("bridge timeout: " + op));
        }
      }, timeoutMs);
    }
    window.chrome.webview.postMessage({ op, id, payload: payload || {} });
  });
}

// 无返回值的窗口操作（拖动/缩放/最小化/关闭）专用：不进 pending、不参与
// 超时诊断——拖动是模态循环且可能超过 5 秒，走 bridgeCall 会被误报超时。
function bridgeFire(op, payload) {
  try {
    window.chrome.webview.postMessage({ op, id: seq++, payload: payload || {} });
  } catch { }
}

if (window.chrome && window.chrome.webview) {
  window.chrome.webview.addEventListener("message", (ev) => {
    const msg = ev.data || {};
    if (msg.type === "reply") {
      const entry = pending.get(msg.id);
      if (!entry) { return; }
      pending.delete(msg.id);
      if (msg.ok) { entry.resolve(msg.data); }
      else { entry.reject(Object.assign(new Error(msg.error || "操作失败"), { detail: msg.errorData })); }
    } else if (msg.type === "push" && msg.event === "status") {
      onStatusPush(msg.data);
    }
  });
}

/* ---------------- 双语文案 ---------------- */

const DICT = {
  brand: ["无界鼠标", "Boundless Mouse"],
  langTitle: ["语言 / Language", "语言 / Language"],
  // 页面
  nav: [["连接", "Connect"], ["布局", "Layout"], ["选项", "Options"], ["指针", "Pointer"], ["关于", "About"]],
  advanced: ["旧界面", "Classic UI"],
  // 状态
  stConnected: ["● 已连接 ", "● Connected ("],
  stConnectedTail: [" 台：", "): "],
  stConnecting: ["● 连接中", "● Connecting"],
  stConnectingFull: ["◌ 正在连接 ", "◌ Connecting to "],
  stWaiting: ["● 已添加 ", "● "],
  stWaitingTail: [" 台电脑，等待连接", " PC(s) added, waiting to connect"],
  stNone: ["○ 尚未添加电脑", "○ No PCs added yet"],
  // 连接页
  connectH: ["连接与配对", "Connection & pairing"],
  connectSub: ["两步完成电脑配对；安全码用于验证同一局域网内的设备。", "Pair two PCs in two steps. The security key verifies devices on your local network."],
  step1: ["本机配对信息", "This PC's pairing details"],
  step1Sub: ["在另一台电脑上使用相同的安全码；机器名可一键复制。", "Use the same security key on the other PC. You can copy this PC's name with one click."],
  machineName: ["机器名", "Machine name"],
  copyName: ["复制机器名", "Copy name"],
  nameCopied: ["机器名已复制，可粘贴到另一台电脑。", "Machine name copied — paste it on the other PC."],
  nameCopyFailed: ["机器名复制失败，请稍后重试。", "Couldn't copy the machine name. Please try again."],
  secKey: ["安全码", "Security key"],
  show: ["显示", "Show"],
  hide: ["隐藏", "Hide"],
  copy: ["复制", "Copy"],
  regenerate: ["重新生成", "Regenerate"],
  keyCopied: ["安全码已复制，请粘贴到另一台电脑。", "Security key copied — paste it on the other PC."],
  copyFailed: ["复制失败，请点「显示」后手动选择文本复制。", "Copy failed — click Show, then select and copy the text manually."],
  keySyncHint: ["所有电脑必须使用相同安全码；修改后记得同步。", "All PCs must use the same key. Sync it after making a change."],
  keyApplied: ["安全码已更新，请同步到所有已配对设备。", "Security key updated — sync it to all paired devices."],
  keyEmpty: ["安全码不能为空，请输入或重新生成。", "The security key can't be empty. Enter one or generate a new key."],
  keyRegenConfirm: ["确定生成新的安全码吗？\n生成后，其他电脑必须填入同一个新安全码才能重新连上。", "Generate a new security key?\nAfter that, the other PCs must enter the same new key to reconnect."],
  keyRegenDone: ["新安全码已生成，请同步到所有已配对设备。", "New security key generated — sync it to all paired devices."],
  step2: ["添加另一台电脑", "Add another PC"],
  step2Sub: ["填写对方的机器名，点连接即可发起配对请求。", "Enter the other PC's machine name and click Connect to send a pairing request."],
  targetPlaceholder: ["对方的机器名", "Other PC's machine name"],
  connectBtn: ["连接", "Connect"],
  connecting: ["连接中…", "Connecting…"],
  targetEmpty: ["请先填写对方的机器名。", "Enter the other PC's machine name first."],
  targetSelf: ["这是本机名称，请填写另一台电脑的机器名。", "That's this PC's own name. Enter the other PC's machine name."],
  layoutFull: ["布局已满（4 台）。请到「布局」页调整后再连接。", "Layout is full (4 PCs). Adjust it on the Layout page first."],
  connectSent: ["已提交连接请求，正在尝试连接 ", "Connection request sent — connecting to "],
  alreadyInLayout: [" 已在布局中，正在尝试重连。", " is already in the layout; reconnecting."],
  phoneCard: ["安卓设备连接（可选）", "Android device connection (optional)"],
  phoneCardSub: ["在安卓设备上打开「无界鼠标」App，选择本机并输入相同安全码即可配对。", "Open Boundless Mouse on your Android device, select this PC, and enter the same security key to pair."],
  phoneDiscoveryOn: ["● 自动发现运行中 · UDP ", "● Auto-discovery active · UDP "],
  phoneDiscoveryOff: ["● 自动发现：未运行", "● Auto-discovery: not running"],
  phoneListNone: ["已连接安卓设备：暂无", "Connected Android devices: none"],
  phoneList: ["已连接：", "Connected: "],
  phoneSendEqualsPc: ["安卓设备上发送等同电脑发送", "Android Send acts like PC Send"],
  phoneSendEqualsPcDesc: ["开启：安卓设备上点发送等同在电脑按回车，直接提交；关闭：只把文字送进当前输入框，不触发发送。", "On: Send on the Android device submits like pressing Enter on the PC. Off: text is only typed into the focused input box."],
  phoneHint: ["看不到本机时，请确认安卓设备与电脑连接同一 Wi-Fi，并允许防火墙访问。", "PC not listed? Connect the Android device to the same Wi-Fi and allow firewall access."],
  openRecv: ["打开接收目录", "Open receive folder"],
  // 布局页
  layoutH: ["屏幕布局", "Screen Layout"],
  layoutSub: ["告诉程序四台电脑在桌面上的相对位置，鼠标才能按方向穿过去。", "Tell the app how the PCs are arranged on the desk so the mouse crosses over in the right direction."],
  segRow: ["单行排列 1×4", "Single row 1×4"],
  segGrid: ["2×2 排列", "2×2 grid"],
  previewCard: ["布局预览", "Layout preview"],
  previewSub: ["高亮的是本机；带设备图标的格子是被控安卓设备。直接拖动格子交换位置，松手即生效并同步到各设备。", "Highlighted is this PC; device icons are controlled Android devices. Drag cells to swap positions — applied and synced on drop."],
  previewDragTip: ["拖到另一格上松手即可交换位置", "Drop onto another cell to swap positions"],
  slotsCard: ["电脑与设备名称", "Machine names"],
  slotsSub: ["按位置填入电脑的机器名，留空表示这个位置不用。被控安卓设备的格子由设备自动同步，名称不可手改，可移出腾出位置。", "Enter PC names by position; leave a slot blank to skip it. Controlled Android slots are synced from the device and can only be removed."],
  slot: ["位置 ", "Slot "],
  slotPhoneBadge: ["设备被控", "Android"],
  slotPhoneHint: ["自动同步 · 名称不可修改", "Auto-synced · name locked"],
  slotRemove: ["移出", "Remove"],
  applyLayout: ["应用布局", "Apply layout"],
  reloadLayout: ["从当前配置重新载入", "Reload from current settings"],
  layoutApplied: ["布局已应用并同步到各设备（现有连接保持不断）。", "Layout applied and synced (existing connections stay open)."],
  layoutAppliedDup: ["布局已应用（重复的机器名已忽略），并已同步。", "Layout applied (duplicate names ignored) and synced."],
  layoutPhoneRemoved: ["安卓设备不占电脑位置，已移出：", "Android devices don't take PC slots; removed: "],
  layoutNoLocal: ["布局里没有本机（", "This PC ("],
  layoutNoLocalTail: ["），四个位置也都填满了。请留一个位置给本机。", ") isn't in the layout and all four slots are full. Leave a slot for this PC."],
  // 选项页
  optionsH: ["选项", "Options"],
  optionsSub: ["这些开关会立即生效，并写入配置文件。", "These toggles take effect immediately and are saved to the settings file."],
  grpSystem: ["系统", "System"],
  grpMouse: ["鼠标行为", "Mouse"],
  grpShare: ["共享", "Sharing"],
  grpNet: ["网络与诊断", "Network & diagnostics"],
  grpMisc: ["兼容与其他", "Compatibility & misc"],
  autoStart: ["开机自启", "Start with Windows"],
  autoStartDesc: ["登录 Windows 后自动在后台启动无界鼠标", "Launch Boundless Mouse automatically in the background after you sign in"],
  autoStartOn: ["已开启：下次登录 Windows 时自动在后台启动", "On — starts automatically in the background the next time you sign in"],
  autoStartOff: ["已关闭：登录 Windows 后不会自动启动", "Off — won't start automatically when you sign in"],
  autoStartFail: ["写入开机启动项失败，可能被安全软件拦截", "Couldn't write the startup entry — it may be blocked by security software"],
  themeLabel: ["外观", "Appearance"],
  themeDesc: ["跟随 Windows 设置，或手动指定浅色/深色", "Follow Windows appearance, or pick light/dark manually"],
  themeSystem: ["跟随系统", "System"],
  themeLight: ["浅色", "Light"],
  themeDark: ["深色", "Dark"],
  easyMouse: ["轻松鼠标", "Easy Mouse"],
  easyMouseDesc: ["鼠标移到屏幕边缘就自动切到另一台电脑", "Switch to the other PC when the mouse reaches a screen edge"],
  circle: ["环绕鼠标", "Wraparound"],
  circleDesc: ["在一排屏幕的最外侧继续移动时，从另一头绕回来", "Moving past the outer edge of a row wraps around to the other side"],
  hideMouse: ["在屏幕边缘隐藏鼠标", "Hide mouse at screen edges"],
  hideMouseDesc: ["切换过程中隐藏指针，减少视觉跳动", "Hide the pointer during switches to reduce visual jumps"],
  corners: ["屏幕角落阻挡", "Corner blocking"],
  cornersDesc: ["鼠标撞到角落时停住，避免误切机器", "Stop the mouse at screen corners to avoid accidental switches"],
  relative: ["相对移动鼠标", "Relative mouse motion"],
  relativeDesc: ["兼容部分游戏和远控软件，通常不需要开", "For some games and remote-control apps; usually leave off"],
  drawMouse: ["在对方屏幕绘制指针", "Draw pointer on remote screen"],
  drawMouseDesc: ["控制另一台电脑时显示一个模拟指针", "Show a simulated pointer while controlling the other PC"],
  shareClip: ["共享剪贴板", "Shared clipboard"],
  shareClipDesc: ["文本、图片可以在两台电脑之间复制粘贴", "Copy and paste text and images between PCs"],
  transferFile: ["传输文件", "File transfer"],
  transferFileDesc: ["把文件拖到另一台电脑的屏幕上即可复制过去", "Drag files onto the other PC's screen to copy them over"],
  transferNeedsClip: ["共享剪贴板未开启，无法传输文件。", "Shared clipboard is off — file transfer needs it."],
  blockSaver: ["阻止其他电脑进入屏保", "Block screensavers"],
  blockSaverDesc: ["在控制期间保持对端屏幕常亮", "Keep the controlled screen awake while in use"],
  sameSubnet: ["仅限同一子网", "Same subnet only"],
  sameSubnetDesc: ["只连接同网段的电脑，更安全", "Only connect to PCs on the same subnet — safer"],
  reverseLookup: ["校验对方 IP 地址", "Validate peer IP address"],
  reverseLookupDesc: ["拒绝与机器名不匹配的连接", "Reject connections whose IP doesn't match the machine name"],
  clipNetStatus: ["显示剪贴板/网络状态提示", "Show clipboard/network status"],
  clipNetStatusDesc: ["在托盘弹出简短的状态通知", "Brief tray notifications for status changes"],
  keyMapping: ["使用键位映射", "Use key mapping"],
  keyMappingDesc: ["保留旧版自定义按键映射（一般用不到）", "Keep the legacy custom key mapping (rarely needed)"],
  hideLogo: ["隐藏登录界面 Logo", "Hide logon screen logo"],
  hideLogoDesc: ["PowerToys 版未实现，此处不可用", "Not implemented in this build — disabled here"],
  cad: ["禁用 Ctrl+Alt+Del 拦截", "Disable Ctrl+Alt+Del interception"],
  cadDesc: ["PowerToys 版未实现，此处不可用", "Not implemented in this build — disabled here"],
  // 指针页
  pointerH: ["指针", "Pointer"],
  pointerSub: ["指针主题 · 晃动放大", "Pointer theme · Shake to zoom"],
  shakeCard: ["晃动放大", "Shake to zoom"],
  shakeToggle: ["快速晃动时临时放大指针", "Enlarge the pointer briefly on a quick shake"],
  shakeDesc: ["在屏幕上快速左右甩动鼠标，指针会临时放大方便寻找，停下约 1 秒后自动还原；安卓设备触控板上快速左右滑动同样有效。", "Shake the pointer quickly left and right on screen — it enlarges so you can spot it, then shrinks back about a second after you stop. Fast left-right swipes on the Android touchpad work the same."],
  shakeJudge: ["判定：快速原地左右甩动（摆幅大、速度快、来回往返）。缓慢平移或来回拖滑块不会触发。", "Trigger: fast in-place left-right shaking (wide, fast, back-and-forth). Slow panning or scrubbing won't trigger it."],
  themeCard: ["指针主题", "Pointer theme"],
  themeDesc: ["整套替换系统指针：箭头、文本、调整、忙碌沙漏全部跟随所选风格；选「默认」或退出无界鼠标即还原系统指针。", "Replaces the whole system cursor set — arrow, text, resize and busy cursors follow the chosen style. Pick Default or exit the app to restore the system pointers."],
  themeImport: ["导入自己的主题：", "Import your own:"],
  themeImportFolder: ["选择文件夹", "Choose folder"],
  themeImportZip: ["选择压缩包", "Choose archive"],
  themeRestore: ["恢复内置", "Restore built-ins"],
  themeRestored: ["内置主题已恢复", "Built-in themes restored"],
  themeDelete: ["删除这套主题", "Delete this theme"],
  sizeLabel: ["指针大小", "Pointer size"],
  scaleNote: ["100% 即与系统指针一样大，最大 300%；「默认」以外的主题都可用，选「默认」时始终跟随系统。", "100% matches the system pointer size, up to 300%; available for every theme except Default, which always follows the system."],
  sheetNote: ["缩略图只展示一枚代表指针；点开可看整套 17 个角色，确认后再点「使用这套」。", "A thumbnail shows one representative pointer; open it to see all 17 roles, then confirm with Use this set."],
  sheetLoading: ["正在生成预览…", "Rendering preview…"],
  sheetNoPreview: ["这套主题暂时无法生成预览，但可以直接应用。", "Preview unavailable for this set — you can still apply it."],
  sheetUse: ["使用这套", "Use this set"],
  sheetInUse: ["正在使用", "In use"],
  sheetClose: ["关闭", "Close"],
  guideCard: ["使用引导", "Guide"],
  guideLines: [
    ["1. 打开上面的「快速晃动时临时放大指针」，在屏幕上快速左右甩动鼠标试试看。", "1. Turn on shake-to-zoom above, then shake the pointer quickly left and right on screen to try it."],
    ["2. 用安卓设备控制电脑时，在触控板上快速左右滑动即可触发，不用满屏找指针。", "2. When controlling the PC from an Android device, just swipe left and right quickly on the touchpad — no need to hunt for the pointer."],
    ["3. 「指针主题」先点缩略图看整套 17 个指针，确认后点「使用这套」即时生效；自带主题之外的风格可以用「选择文件夹 / 选择压缩包」导入，不满意点卡片右上角 ✕ 删除。", "3. Tap a theme thumbnail to preview all 17 pointers, then hit Use this set to apply it. Bring in other styles with Choose folder / Choose archive, and remove one with the ✕ on its card."],
    ["4. 选「默认」会立刻还原系统指针；关闭程序时无论选哪套主题都会还原，不会留在系统里。", "4. Choosing Default restores the system pointers immediately; exiting the app always restores them too, so nothing is left behind."],
    ["5. 若程序异常退出导致指针没有还原，重新打开一次无界鼠标即可恢复。", "5. If the app exits abnormally and leaves a custom pointer behind, simply start Boundless Mouse once more to restore it."],
  ],
  // 关于页
  aboutH: ["关于", "About"],
  aboutSub: ["自编译的无界鼠标，不依赖 PowerToys 主程序。", "A self-built Boundless Mouse that runs without the PowerToys suite."],
  versionCard: ["版本信息", "Version info"],
  kVersion: ["版本", "Version"],
  kRuntime: ["运行时", "Runtime"],
  vRuntime: [".NET 10 自包含（x64）", ".NET 10 self-contained (x64)"],
  kPorts: ["通信端口", "Ports"],
  kSettings: ["配置文件", "Settings file"],
  openLogs: ["打开日志目录", "Open log folder"],
  quitBtn: ["退出程序", "Quit app"],
  quitConfirm: ["确定退出无界鼠标吗？\n两台电脑将无法继续互相控制，直到再次启动。", "Quit Boundless Mouse?\nThe PCs won't control each other until the app starts again."],
  creditsCard: ["来源", "Credits"],
  creditsText: ["本程序由 PowerToys 开源仓库的 MouseWithoutBorders 模块编译，仅重做了设置界面，配对与传输逻辑保持原样。", "Built from the MouseWithoutBorders module of the open-source PowerToys repo. Only the settings UI was rebuilt — pairing and transfer logic are unchanged."],
  // 状态 pill（标题栏小胶囊）
  pillMachines: [" 台", " up"],
  pillConnecting: ["连接中", "Connecting"],
  pillWaiting: ["等待连接", "Waiting"],
  pillIdle: ["未连接", "Offline"],
  // 弹窗
  modalTitle: ["无界鼠标", "Boundless Mouse"],
  ok: ["确定", "OK"],
  cancel: ["取消", "Cancel"],
  langSystem: ["系统", "Sys"],
};

/* ---------------- 工具 ---------------- */

let pref = "system";
let en = false;

function isSystemEn() { return !(navigator.language || "zh").toLowerCase().startsWith("zh"); }
function t(key) { return Array.isArray(key) ? key[en ? 1 : 0] : key; }

function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === "class") { node.className = v; }
    else if (k === "text") { node.textContent = v; }
    else if (k.startsWith("on")) { node.addEventListener(k.slice(2).toLowerCase(), v); }
    else if (v !== null && v !== undefined) { node.setAttribute(k, v); }
  }
  for (const child of children) {
    if (child == null) { continue; }
    node.append(child);
  }
  return node;
}

async function copyText(text) {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    try {
      const box = el("textarea", { style: "position:fixed;opacity:0" });
      box.value = text;
      document.body.append(box);
      box.select();
      const ok = document.execCommand("copy");
      box.remove();
      return ok;
    } catch {
      return false;
    }
  }
}

function confirmModal(text, okText) {
  return new Promise((resolve) => {
    const modal = document.getElementById("modal");
    document.getElementById("modalTitle").textContent = t(DICT.modalTitle);
    document.getElementById("modalBody").textContent = text;
    document.getElementById("modalOk").textContent = okText || t(DICT.ok);
    document.getElementById("modalCancel").textContent = t(DICT.cancel);
    const done = (result) => {
      modal.hidden = true;
      ok.removeEventListener("click", onOk);
      cancel.removeEventListener("click", onCancel);
      mask.removeEventListener("click", onCancel);
      resolve(result);
    };
    const ok = document.getElementById("modalOk");
    const cancel = document.getElementById("modalCancel");
    const mask = document.getElementById("modalMask");
    const onOk = () => done(true);
    const onCancel = () => done(false);
    ok.addEventListener("click", onOk);
    cancel.addEventListener("click", onCancel);
    mask.addEventListener("click", onCancel);
    modal.hidden = false;
    ok.focus();
  });
}

/* ---------------- 全局状态 ---------------- */

let state = null;
let status = null;
const refs = {}; // 各页控件引用

function applyPref() {
  pref = (state && state.pref) || "system";
  en = pref === "en" || (pref === "system" && isSystemEn());
  document.documentElement.lang = en ? "en" : "zh-CN";
}

// 主题三态：跟随系统移除 data-theme（回到 prefers-color-scheme），手动模式
// 写 html[data-theme]，CSS 侧用 color-scheme + light-dark() 整体翻转。
function applyTheme() {
  const root = document.documentElement;
  const t = (state && state.theme) || "system";
  if (t === "light" || t === "dark") { root.setAttribute("data-theme", t); }
  else { root.removeAttribute("data-theme"); }
}


/* ---------------- 静态文案与导航 ---------------- */

function applyStaticTexts() {
  document.getElementById("brandName").textContent = t(DICT.brand);
  // 语言按钮与旧界面一致：显示「点击后切到的语言」，点了立即生效。
  document.getElementById("langBtn").textContent = en ? "中文" : "EN";
  const labels = document.querySelectorAll("#navGroup .nav-item .nav-label");
  DICT.nav.forEach((pair, i) => {
    if (!labels[i]) { return; }
    const text = t(pair);
    labels[i].textContent = text;
    // 窄窗口只留图标，标签文字挂到 title 上兜底
    labels[i].closest(".nav-item").title = text;
  });
  const advLabel = document.getElementById("legacyBtn").querySelector(".nav-label");
  advLabel.textContent = t(DICT.advanced);
  advLabel.closest(".nav-item").title = t(DICT.advanced);
  document.getElementById("versionLabel").textContent = state.version;
  document.title = t(DICT.brand);
}

function selectPage(name) {
  document.querySelectorAll("#navGroup .nav-item").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.page === name);
  });
  document.querySelectorAll(".page").forEach((page) => {
    page.hidden = page.id !== "page-" + name;
  });
}

/* ---------------- 通用控件 ---------------- */

function makeToggle(titleKey, descKey, getValue, onChange, enabled = true, feedbackNode = null) {
  const input = el("input", { type: "checkbox", "aria-label": t(titleKey) });
  input.checked = !!getValue();
  const row = el(
    "div",
    { class: "toggle-row" + (enabled ? "" : " disabled") },
    el("div", { class: "toggle-text" },
      el("div", { class: "toggle-title", text: t(titleKey) }),
      el("div", { class: "toggle-desc", text: t(descKey) })),
    el("label", { class: "switch" }, input, el("span", { class: "knob" })),
  );
  const obj = {
    row,
    input,
    set(v) { input.checked = !!v; },
    setEnabled(v) {
      input.disabled = !v;
      row.classList.toggle("disabled", !v);
    },
  };
  if (onChange && enabled) {
    input.addEventListener("change", async () => {
      try {
        await onChange(input.checked);
      } catch (ex) {
        input.checked = !input.checked; // 失败回滚视觉
        showFeedback(feedbackNode || refs.optionsFeedback, ex.message, "err");
      }
    });
  } else {
    input.disabled = true;
  }
  return obj;
}

function makeCard(titleKey, subKey, opts = {}) {
  const h2 = el("h2");
  if (opts.step) { h2.append(el("span", { class: "step-badge", text: String(opts.step) })); }
  h2.append(document.createTextNode(t(titleKey)));
  const card = el("div", { class: "card" }, h2);
  if (subKey) { card.append(el("p", { class: "card-sub", text: t(subKey) })); }
  return card;
}

function showFeedback(node, text, kind) {
  if (!node) { return; }
  node.textContent = text || "";
  node.className = "feedback" + (kind ? " " + kind : "");
  if (kind === "err") {
    // 长页面里出错的操作可能在视口外；只做最小滚动，不改动页面结构。
    node.scrollIntoView?.({ block: "nearest" });
  }
  if (text) {
    clearTimeout(node._timer);
    node._timer = setTimeout(() => {
      node.textContent = "";
      node.className = "feedback";
    }, 6000);
  }
}

/* ---------------- 连接页 ---------------- */

function buildConnectPage(page) {
  page.append(el("div", { class: "page-heading" },
    el("h1", { text: t(DICT.connectH) }),
    el("p", { text: t(DICT.connectSub) })));

  // 状态卡
  refs.connectionState = el("div", { class: "card-row", text: "" });
  refs.connectionState.style.fontWeight = "600";
  page.append(el("div", { class: "card" }, refs.connectionState));

  // 第一步：本机配对信息
  const card1 = makeCard(DICT.step1, DICT.step1Sub, { step: 1 });
  card1.append(
    el("div", { class: "card-row" },
      el("div", { class: "field-label", text: t(DICT.machineName) }),
      el("div", { class: "field-value", text: state.machineName, style: "flex:1" }),
      el("button", {
        class: "btn small",
        text: t(DICT.copyName),
        onclick: async () => {
          const ok = await copyText(state.machineName);
          showFeedback(refs.keyFeedback, ok ? t(DICT.nameCopied) : t(DICT.nameCopyFailed), ok ? "ok" : "err");
        },
      })),
  );
  // autocomplete=off：阻止 Chromium 在安全码框上弹"生成密码"气泡。
  refs.keyInput = el("input", { class: "text-input", type: "password", spellcheck: "false", autocomplete: "off" });
  refs.keyInput.value = state.key || "";
  refs.keyInput.addEventListener("change", applyKeyFromInput);
  refs.keyReveal = el("button", { class: "btn small", text: t(DICT.show), onclick: toggleKeyReveal });
  card1.append(
    el("div", { class: "card-row" },
      el("div", { class: "field-label", text: t(DICT.secKey) }),
      refs.keyInput,
      refs.keyReveal,
      el("button", {
        class: "btn small",
        text: t(DICT.copy),
        onclick: async () => {
          refs.keyInput.type = "text";
          refs.keyReveal.textContent = t(DICT.hide);
          const ok = await copyText(refs.keyInput.value.trim());
          showFeedback(refs.keyFeedback, ok ? t(DICT.keyCopied) : t(DICT.copyFailed), ok ? "ok" : "err");
        },
      }),
      el("button", {
        class: "btn small",
        text: t(DICT.regenerate),
        onclick: async () => {
          if (!(await confirmModal(t(DICT.keyRegenConfirm)))) { return; }
          try {
            const data = await bridgeCall("key.generate");
            refs.keyInput.value = data.key;
            showFeedback(refs.keyFeedback, t(DICT.keyRegenDone), "ok");
          } catch (ex) {
            showFeedback(refs.keyFeedback, ex.message, "err");
          }
        },
      })),
  );
  refs.keyFeedback = el("div", { class: "feedback", text: t(DICT.keySyncHint) });
  card1.append(refs.keyFeedback);
  page.append(card1);

  // 第二步：添加另一台电脑
  const card2 = makeCard(DICT.step2, DICT.step2Sub, { step: 2 });
  refs.targetInput = el("input", { class: "text-input", type: "text", placeholder: t(DICT.targetPlaceholder), spellcheck: "false" });
  refs.connectBtn = el("button", { class: "btn primary", text: t(DICT.connectBtn), onclick: connectTarget });
  refs.targetInput.addEventListener("keydown", (e) => {
    if (e.key === "Enter" && !refs.connectBtn.disabled) { connectTarget(); }
  });
  card2.append(el("div", { class: "card-row" }, refs.targetInput, refs.connectBtn));
  refs.targetFeedback = el("div", { class: "feedback" });
  card2.append(refs.targetFeedback);
  page.append(card2);

  // 手机发送方式开关（放在手机连接卡之前）
  refs.phoneSendFeedback = el("div", { class: "feedback" });
  refs.phoneSendToggle = makeToggle(
    DICT.phoneSendEqualsPc,
    DICT.phoneSendEqualsPcDesc,
    () => state.phoneSendEqualsPc,
    async (v) => {
      state = await bridgeCall("settings.set", { name: "phoneSendEqualsPc", value: v });
      refs.phoneSendToggle.set(state.phoneSendEqualsPc);
      showFeedback(refs.phoneSendFeedback, "", "");
    },
    true,
    refs.phoneSendFeedback,
  );
  page.append(el("div", { class: "card" }, refs.phoneSendToggle.row, refs.phoneSendFeedback));

  // 手机连接卡
  const phoneCard = makeCard(DICT.phoneCard, DICT.phoneCardSub);
  refs.phoneDiscovery = el("div", { class: "card-row", text: "" });
  refs.phoneDiscovery.style.fontWeight = "600";
  refs.phoneList = el("div", { class: "card-row", text: "" });
  phoneCard.append(
    refs.phoneDiscovery,
    refs.phoneList,
    el("div", { class: "card-row", text: t(DICT.phoneHint) }),
    el("div", { class: "card-row" }, el("button", {
      class: "btn small",
      text: t(DICT.openRecv),
      onclick: () => bridgeCall("recv.open").catch((ex) => showFeedback(refs.phoneList, ex.message, "err")),
    })),
  );
  page.append(phoneCard);
}

function toggleKeyReveal() {
  const masked = refs.keyInput.type === "password";
  refs.keyInput.type = masked ? "text" : "password";
  refs.keyReveal.textContent = masked ? t(DICT.hide) : t(DICT.show);
}

async function applyKeyFromInput() {
  try {
    await bridgeCall("key.apply", { key: refs.keyInput.value });
    showFeedback(refs.keyFeedback, t(DICT.keyApplied), "ok");
  } catch (ex) {
    showFeedback(refs.keyFeedback, ex.message, "err");
  }
}

async function connectTarget() {
  const target = refs.targetInput.value.trim();
  if (!target) {
    showFeedback(refs.targetFeedback, t(DICT.targetEmpty), "err");
    return;
  }

  refs.connectBtn.disabled = true;
  refs.connectBtn.textContent = t(DICT.connecting);
  try {
    try {
      await bridgeCall("connect", { target, key: refs.keyInput.value });
      showFeedback(refs.targetFeedback, t(DICT.connectSent) + target + "。", "ok");
      refs.targetInput.value = "";
    } catch (ex) {
      if (ex.detail && ex.detail.code === "layout_full") {
        const replaced = ex.detail.replaced || "";
        const text = t(DICT.layoutFull) + "\n" + ex.message;
        if (await confirmModal(text)) {
          await bridgeCall("connect", { target, allowReplace: true, key: refs.keyInput.value });
          showFeedback(refs.targetFeedback, t(DICT.connectSent) + target + "。", "ok");
          refs.targetInput.value = "";
        } else {
          showFeedback(refs.targetFeedback, text, "err");
        }
      } else {
        showFeedback(refs.targetFeedback, ex.message, "err");
      }
    }
  } finally {
    refs.connectBtn.disabled = false;
    refs.connectBtn.textContent = t(DICT.connectBtn);
  }
}

/* ---------------- 布局页 ---------------- */

function buildLayoutPage(page) {
  page.append(el("div", { class: "page-heading" },
    el("h1", { text: t(DICT.layoutH) }),
    el("p", { text: t(DICT.layoutSub) })));

  // 单行/2×2 分段
  refs.layoutSeg = el("div", { class: "segmented" },
    el("button", { text: t(DICT.segRow), onclick: () => setOneRow(true) }),
    el("button", { text: t(DICT.segGrid), onclick: () => setOneRow(false) }));
  page.append(el("div", { class: "card-row", style: "margin-bottom:16px" }, refs.layoutSeg));

  // 预览
  const previewCard = makeCard(DICT.previewCard, DICT.previewSub);
  refs.matrixPreview = el("div", { class: "matrix-preview" });
  previewCard.append(refs.matrixPreview);
  page.append(previewCard);

  // 槽位
  const slotsCard = makeCard(DICT.slotsCard, DICT.slotsSub);
  refs.slotInputs = [];
  refs.slotRows = [];
  for (let i = 0; i < 4; i++) {
    const input = el("input", { class: "text-input", type: "text", spellcheck: "false", style: "max-width:280px" });
    input.addEventListener("input", () => refreshMatrixPreview());
    refs.slotInputs.push(input);
    const row = el("div", { class: "card-row slot-row" },
      el("div", { class: "field-label", text: t(DICT.slot) + (i + 1) }),
      input);
    slotsCard.append(row);
    refs.slotRows.push(row);
  }
  refs.slotRowExtras = refs.slotRows.map((row) => {
    const extra = el("div", { class: "slot-extra" });
    row.append(extra);
    return extra;
  });
  page.append(slotsCard);

  // 操作按钮
  page.append(el("div", { class: "card-row" },
    el("button", { class: "btn primary", text: t(DICT.applyLayout), onclick: () => applyLayout() }),
    el("button", { class: "btn", text: t(DICT.reloadLayout), onclick: reloadLayout })));
  refs.layoutFeedback = el("div", { class: "feedback" });
  page.append(refs.layoutFeedback);

  loadLayoutFromSettings();
}

function setOneRow(oneRow) {
  refs.layoutSeg.children[0].classList.toggle("active", oneRow);
  refs.layoutSeg.children[1].classList.toggle("active", !oneRow);
  refreshMatrixPreview();
}

// 根据槽位当前名字匹配后端同步的手机类型，避免用户改了别格名字后标签错位。
function slotTypeAt(i) {
  const name = (refs.slotInputs[i].value || "").trim().toLowerCase();
  if (!name) { return ""; }
  const types = state.matrixTypes || [];
  const names = state.matrix || [];
  for (let j = 0; j < types.length; j++) {
    if (types[j] === "nodePhone" && (names[j] || "").trim().toLowerCase() === name) { return "nodePhone"; }
  }
  const local = (state.machineName || "").trim().toLowerCase();
  return name === local ? "local" : "pc";
}

const PHONE_SVG = '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="6" y="2" width="12" height="20" rx="2.5"></rect><line x1="10" y1="18" x2="14" y2="18"></line></svg>';

function renderSlotRows() {
  refs.slotInputs.forEach((input, i) => {
    const isPhone = slotTypeAt(i) === "nodePhone";
    input.readOnly = isPhone;
    input.classList.toggle("phone-locked", isPhone);
    const extra = refs.slotRowExtras[i];
    extra.textContent = "";
    if (isPhone) {
      const badge = el("span", { class: "phone-badge" });
      badge.innerHTML = PHONE_SVG;
      badge.append(el("span", { text: t(DICT.slotPhoneBadge) }));
      extra.append(badge, el("span", { class: "slot-hint", text: t(DICT.slotPhoneHint) }));
      const btn = el("button", { class: "btn small", type: "button", text: t(DICT.slotRemove) });
      btn.addEventListener("click", () => removePhoneSlot(i));
      extra.append(btn);
    }
  });
}

function loadLayoutFromSettings() {
  refs.slotInputs.forEach((input, i) => {
    input.value = state.matrix[i] || "";
  });
  setOneRow(!!state.oneRow);
  renderSlotRows();
}

async function reloadLayout() {
  try {
    const data = await bridgeCall("layout.reload");
    if (data) {
      state.matrix = data.matrix || state.matrix;
      if (data.matrixTypes) { state.matrixTypes = data.matrixTypes; }
      state.oneRow = data.oneRow;
    }
  } catch (_) { /* 后端不可达时用已有状态填充 */ }
  loadLayoutFromSettings();
}

let previewDragIndex = null;

function clearPreviewDragStyles() {
  if (!refs.matrixPreview) { return; }
  refs.matrixPreview.querySelectorAll(".mp-cell.dragging, .mp-cell.drag-over").forEach((c) => {
    c.classList.remove("dragging", "drag-over");
  });
}

function swapPreviewSlots(from, to) {
  if (!Number.isInteger(from) || !Number.isInteger(to) || from < 0 || from >= 4 || to < 0 || to >= 4 || from === to) { return; }
  const tmp = refs.slotInputs[from].value;
  refs.slotInputs[from].value = refs.slotInputs[to].value;
  refs.slotInputs[to].value = tmp;
  refreshMatrixPreview();
  applyLayout();
}

function refreshMatrixPreview() {
  const local = (state.machineName || "").trim().toLowerCase();
  refs.matrixPreview.className = "matrix-preview " + (refs.layoutSeg.children[0].classList.contains("active") ? "one-row" : "two-by-two");
  refs.matrixPreview.textContent = "";
  for (let i = 0; i < 4; i++) {
    const name = (refs.slotInputs[i].value || "").trim();
    const kind = slotTypeAt(i);
    const cell = el("div", { class: "mp-cell", draggable: "true", title: t(DICT.previewDragTip) });
    if (!name) {
      cell.classList.add("empty");
      cell.textContent = t(DICT.slot) + (i + 1);
    } else if (kind === "nodePhone") {
      cell.classList.add("phone-node");
      const head = el("div", { class: "mp-phone-head" });
      head.innerHTML = PHONE_SVG;
      head.append(el("span", { text: name }));
      cell.append(head, el("div", { class: "mp-phone-sub", text: t(DICT.slotPhoneBadge) }));
    } else {
      cell.textContent = name;
      if (name.toLowerCase() === local) { cell.classList.add("local"); }
    }
    cell.addEventListener("dragstart", (e) => {
      previewDragIndex = i;
      cell.classList.add("dragging");
      if (e.dataTransfer) {
        e.dataTransfer.effectAllowed = "move";
        e.dataTransfer.setData("text/plain", String(i));
      }
    });
    cell.addEventListener("dragend", () => {
      previewDragIndex = null;
      clearPreviewDragStyles();
    });
    cell.addEventListener("dragover", (e) => {
      e.preventDefault();
      if (e.dataTransfer) { e.dataTransfer.dropEffect = "move"; }
      cell.classList.add("drag-over");
    });
    cell.addEventListener("dragleave", () => {
      cell.classList.remove("drag-over");
    });
    cell.addEventListener("drop", (e) => {
      e.preventDefault();
      e.stopPropagation();
      cell.classList.remove("drag-over");
      let from = previewDragIndex;
      if (from === null && e.dataTransfer) { from = parseInt(e.dataTransfer.getData("text/plain"), 10); }
      previewDragIndex = null;
      clearPreviewDragStyles();
      swapPreviewSlots(from, i);
    });
    refs.matrixPreview.append(cell);
  }
  if (refs.slotRows) { renderSlotRows(); }
}

async function removePhoneSlot(index) {
  if (refs.slotInputs[index]) {
    refs.slotInputs[index].value = "";
  }
  await applyLayout();
}

async function applyLayout() {
  try {
    const slots = refs.slotInputs.map((input) => input.value);
    const oneRow = refs.layoutSeg.children[0].classList.contains("active");
    const data = await bridgeCall("layout.apply", { slots, oneRow });
    state.matrix = data.matrix;
    if (data.matrixTypes) { state.matrixTypes = data.matrixTypes; }
    state.oneRow = data.oneRow;
    loadLayoutFromSettings();
    let message = t(data.duplicateRemoved ? DICT.layoutAppliedDup : DICT.layoutApplied);
    const phones = data.phonesRemoved || [];
    if (phones.length) {
      message += " " + t(DICT.layoutPhoneRemoved) + phones.join("、");
    }
    showFeedback(refs.layoutFeedback, message, "ok");
  } catch (ex) {
    showFeedback(refs.layoutFeedback, ex.message, "err");
  }
}

/* ---------------- 选项页 ---------------- */

function buildOptionsPage(page) {
  page.append(el("div", { class: "page-heading" },
    el("h1", { text: t(DICT.optionsH) }),
    el("p", { text: t(DICT.optionsSub) })));

  const mk = (title, desc, name) => makeToggle(title, desc, () => state[name], async (v) => {
    state = await bridgeCall("settings.set", { name, value: v });
    syncOptionToggles();
  });

  const systemCard = makeCard(DICT.grpSystem);
  refs.autoStartToggle = makeToggle(DICT.autoStart, DICT.autoStartDesc, () => state.autoStartOn, async (v) => {
    const data = await bridgeCall("autostart.set", { value: v });
    refs.autoStartToggle.set(data.enabled);
    refs.autoStartHint.textContent = data.enabled
      ? (data.ok ? t(DICT.autoStartOn) : t(DICT.autoStartFail))
      : t(DICT.autoStartOff);
  });
  refs.autoStartHint = el("div", { class: "card-row", style: "font-size:12px;color:var(--text-2)" });
  syncAutoStartHint();
  systemCard.append(refs.autoStartToggle.row, refs.autoStartHint);

  // 外观三选项：跟随系统 / 浅色 / 深色（写 ui-theme.txt，原地生效）。
  refs.themeSeg = el("div", { class: "segmented" });
  const themeOptions = [["system", DICT.themeSystem], ["light", DICT.themeLight], ["dark", DICT.themeDark]];
  themeOptions.forEach(([value, label]) => {
    refs.themeSeg.append(el("button", { text: t(label), onclick: async () => {
      try {
        const data = await bridgeCall("theme.set", { pref: value });
        state.theme = data.pref;
        applyTheme();
        syncThemeSeg();
      } catch (ex) {
        showFeedback(refs.optionsFeedback, ex.message, "err");
      }
    } }));
  });
  systemCard.append(
    el("div", { class: "toggle-row" },
      el("div", { class: "toggle-text" },
        el("div", { class: "toggle-title", text: t(DICT.themeLabel) }),
        el("div", { class: "toggle-desc", text: t(DICT.themeDesc) })),
      refs.themeSeg));

  const mouseCard = makeCard(DICT.grpMouse);
  refs.optToggles = {
    easyMouse: mk(DICT.easyMouse, DICT.easyMouseDesc, "easyMouse"),
    circle: mk(DICT.circle, DICT.circleDesc, "circle"),
    hideMouse: mk(DICT.hideMouse, DICT.hideMouseDesc, "hideMouse"),
    corners: mk(DICT.corners, DICT.cornersDesc, "corners"),
    relativeMotion: mk(DICT.relative, DICT.relativeDesc, "relativeMotion"),
    drawMouse: mk(DICT.drawMouse, DICT.drawMouseDesc, "drawMouse"),
  };
  mouseCard.append(...Object.values(refs.optToggles).map((tg) => tg.row));

  const shareCard = makeCard(DICT.grpShare);
  refs.optToggles.shareClipboard = mk(DICT.shareClip, DICT.shareClipDesc, "shareClipboard");
  refs.optToggles.transferFile = mk(DICT.transferFile, DICT.transferFileDesc, "transferFile");
  refs.optToggles.blockScreenSaver = mk(DICT.blockSaver, DICT.blockSaverDesc, "blockScreenSaver");
  shareCard.append(refs.optToggles.shareClipboard.row, refs.optToggles.transferFile.row, refs.optToggles.blockScreenSaver.row);

  const netCard = makeCard(DICT.grpNet);
  refs.optToggles.sameSubnet = mk(DICT.sameSubnet, DICT.sameSubnetDesc, "sameSubnet");
  refs.optToggles.reverseLookup = mk(DICT.reverseLookup, DICT.reverseLookupDesc, "reverseLookup");
  refs.optToggles.clipNetStatus = mk(DICT.clipNetStatus, DICT.clipNetStatusDesc, "clipNetStatus");
  netCard.append(...[refs.optToggles.sameSubnet, refs.optToggles.reverseLookup, refs.optToggles.clipNetStatus].map((tg) => tg.row));

  const miscCard = makeCard(DICT.grpMisc);
  miscCard.append(
    makeToggle(DICT.keyMapping, DICT.keyMappingDesc, () => false, null).row,
    makeToggle(DICT.hideLogo, DICT.hideLogoDesc, () => false, null).row,
    makeToggle(DICT.cad, DICT.cadDesc, () => false, null).row);

  refs.optionsFeedback = el("div", { class: "feedback" });
  page.append(systemCard, mouseCard, shareCard, netCard, miscCard, refs.optionsFeedback);
  syncOptionToggles();
  syncThemeSeg();
}

function syncOptionToggles() {
  for (const [name, tg] of Object.entries(refs.optToggles)) {
    tg.set(state[name]);
  }
  // 文件传输依赖共享剪贴板（联动同旧界面）。
  refs.optToggles.transferFile.setEnabled(state.shareClipboard);
}

function syncThemeSeg() {
  const prefTheme = (state && state.theme) || "system";
  const order = ["system", "light", "dark"];
  refs.themeSeg.childNodes.forEach((btn, i) => {
    btn.classList.toggle("active", order[i] === prefTheme);
  });
}

function syncAutoStartHint() {
  refs.autoStartHint.textContent = state.autoStartRegistered ? t(DICT.autoStartOn) : t(DICT.autoStartOff);
}

/* ---------------- 指针页 ---------------- */

// 主题不再是写死的 6 项：清单由后端主题仓库给出（内置 + 导入），
// 缩略图与 17 角色预览条都按需向后端要 data URL（缩略图和预览分开取，
// 网格首次铺开时不用顺手生成整套预览），导入/删除后整块重渲染。
const THEME_THUMBS = new Map();   // id -> Promise<data URL>（始终缓存 Promise，重绘/重复点击才能接着 .then）
const THEME_PREVIEWS = new Map();

function themeName(item) { return en ? item.nameEn : item.nameZh; }
function themeSub(item) { return en ? item.subEn : item.subZh; }

function themeArt(cache, op, field, id) {
  const hit = cache.get(id);
  if (hit) { return hit; }
  // 注意：只能缓存 Promise，解析后不能把缓存改写成字符串——
  // 否则重绘网格 / 再次点同一张卡时 .then 不存在，直接抛错（卡片只剩一张、点不开预览）。
  const pending = bridgeCall(op, { id })
    .then((r) => r && r[field] ? r[field] : "")
    .catch(() => "");
  cache.set(id, pending);
  return pending;
}

function themeThumb(id) { return themeArt(THEME_THUMBS, "pointer.thumb", "thumb", id); }
function themePreview(id) { return themeArt(THEME_PREVIEWS, "pointer.preview", "preview", id); }

function clearThemeArt() {
  THEME_THUMBS.clear();
  THEME_PREVIEWS.clear();
}

/* 主题详情弹层：卡片里只有一枚缩略图，点开才铺开整套 17 个指针，应用在弹层里确认 */
let pointerSheet = null;
function ensurePointerSheet() {
  if (pointerSheet) { return pointerSheet; }
  const mask = el("div", { class: "sheet-mask" });
  const title = el("div", { class: "sheet-title" });
  const sub = el("div", { class: "sheet-sub" });
  const img = el("img", { class: "sheet-img", alt: "" });
  const note = el("div", { class: "sheet-note", text: t(DICT.sheetNote) });
  const applyBtn = el("button", { class: "btn primary small", text: t(DICT.sheetUse) });
  const closeBtn = el("button", { class: "btn small", text: t(DICT.sheetClose) });
  const card = el("div", { class: "sheet-card" },
    el("div", { class: "sheet-head" }, title, sub),
    img,
    note,
    el("div", { class: "sheet-actions" }, closeBtn, applyBtn));
  const root = el("div", { class: "pointer-sheet", hidden: "" }, mask, card);
  const close = () => { root.hidden = true; };
  mask.addEventListener("click", close);
  closeBtn.addEventListener("click", close);
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && !root.hidden) { close(); }
  });
  applyBtn.addEventListener("click", async () => {
    const id = pointerSheet.id;
    if (!id || id === state.pointer.theme || refs.pointerBusy) { close(); return; }
    const previous = state.pointer.theme;
    refs.pointerBusy = true;
    applyBtn.disabled = true;
    refs.themeCards.forEach((item) => { item.card.disabled = true; });
    showFeedback(refs.pointerFeedback, "");
    try {
      state.pointer = await bridgeCall("pointer.set", { theme: id });
      syncPointerRows();
      close();
    } catch (ex) {
      state.pointer.theme = previous;
      showFeedback(refs.pointerFeedback, ex.message, "err");
    } finally {
      refs.pointerBusy = false;
      applyBtn.disabled = false;
      syncPointerRows();
    }
  });
  document.body.append(root);
  pointerSheet = { root, title, sub, img, note, applyBtn, id: "" };
  return pointerSheet;
}

function openPointerSheet(id) {
  const item = (state.pointer.themes || []).find((x) => x.id === id);
  if (!item) { return; }
  const sheet = ensurePointerSheet();
  sheet.id = id;
  sheet.title.textContent = themeName(item);
  sheet.sub.textContent = themeSub(item);
  sheet.img.removeAttribute("src");
  sheet.note.textContent = t(DICT.sheetLoading);
  themePreview(id).then((preview) => {
    if (sheet.id !== id) { return; }
    if (preview) {
      sheet.img.src = preview;
      sheet.note.textContent = t(DICT.sheetNote);
    } else {
      sheet.note.textContent = t(DICT.sheetNoPreview);
    }
  });
  const active = id === state.pointer.theme;
  sheet.applyBtn.textContent = active ? t(DICT.sheetInUse) : t(DICT.sheetUse);
  sheet.applyBtn.disabled = active;
  sheet.root.hidden = false;
}


function buildPointerPage(page) {
  page.append(el("div", { class: "page-heading" },
    el("h1", { text: t(DICT.pointerH) }),
    el("p", { text: t(DICT.pointerSub) })));

  const p = state.pointer;

  // 晃动放大卡
  const shakeCard = makeCard(DICT.shakeCard);
  refs.pointerFeedback = el("div", { class: "feedback", role: "status", "aria-live": "polite" });
  refs.shakeToggle = makeToggle(DICT.shakeToggle, DICT.shakeDesc, () => p.shakeEnlarge, async (v) => {
    state.pointer = await bridgeCall("pointer.set", { shakeEnlarge: v });
    showFeedback(refs.pointerFeedback, "");
    syncPointerRows();
  }, true, refs.pointerFeedback);
  shakeCard.append(refs.shakeToggle.row, el("div", { class: "card-row", style: "font-size:12px;color:var(--muted)", text: t(DICT.shakeJudge) }));
  page.append(shakeCard);

  // 指针主题卡
  const themeCard = makeCard(DICT.themeCard);
  themeCard.append(el("div", { class: "card-row", style: "font-size:12.5px;color:var(--text-2);line-height:1.6", text: t(DICT.themeDesc) }));

  refs.themeCards = [];
  refs.themeGrid = el("div", { class: "theme-grid" });
  renderThemeGrid();

  const importFolderBtn = el("button", { class: "btn small", type: "button", text: t(DICT.themeImportFolder) });
  const importZipBtn = el("button", { class: "btn small", type: "button", text: t(DICT.themeImportZip) });
  const restoreBtn = el("button", { class: "btn small", type: "button", text: t(DICT.themeRestore) });
  importFolderBtn.addEventListener("click", () => importTheme("folder"));
  importZipBtn.addEventListener("click", () => importTheme("zip"));
  restoreBtn.addEventListener("click", () => restoreBuiltinThemes());
  const tools = el("div", { class: "theme-tools" },
    el("div", { class: "theme-tools-label", text: t(DICT.themeImport) }),
    importFolderBtn, importZipBtn, restoreBtn);

  themeCard.append(el("div", { class: "card-row" }, tools), el("div", { class: "card-row" }, refs.themeGrid));

  // 指针大小滑条（对猫咪/像素主题生效；默认主题跟随系统尺寸）
  refs.scaleRange = el("input", { type: "range", min: "100", max: "300", step: "10" });
  refs.scaleValue = el("div", { class: "field-label scale-value", text: "" });
  refs.scaleRange.addEventListener("input", () => {
    refs.scaleValue.textContent = refs.scaleRange.value + "%";
  });
  refs.scaleRange.addEventListener("change", async () => {
    const previous = state.pointer.scale || 100;
    const requested = Number(refs.scaleRange.value);
    refs.pointerBusy = true;
    refs.scaleRange.disabled = true;
    refs.themeCards.forEach((item) => { item.card.disabled = true; });
    try {
      state.pointer = await bridgeCall("pointer.set", { scale: requested });
      showFeedback(refs.pointerFeedback, "");
    } catch (ex) {
      refs.scaleRange.value = previous;
      refs.scaleValue.textContent = previous + "%";
      showFeedback(refs.pointerFeedback, ex.message, "err");
    } finally {
      refs.pointerBusy = false;
      syncPointerRows();
    }
  });
  refs.scaleNote = el("div", { class: "card-row", style: "font-size:12px;color:var(--muted)", text: t(DICT.scaleNote) });
  themeCard.append(
    el("div", { class: "card-row scale-row" },
      el("div", { class: "field-label", text: t(DICT.sizeLabel) }),
      refs.scaleRange,
      refs.scaleValue),
    refs.scaleNote,
    refs.pointerFeedback);
  page.append(themeCard);

  // 引导卡
  const guideCard = makeCard(DICT.guideCard);
  DICT.guideLines.forEach((line) => {
    guideCard.append(el("div", { class: "card-row", style: "font-size:12.5px;color:var(--text-2);line-height:1.6", text: t(line) }));
  });
  page.append(guideCard);

  syncPointerRows();
}

function renderThemeGrid() {
  const grid = refs.themeGrid;
  if (!grid) { return; }

  grid.textContent = "";
  refs.themeCards = [];
  const list = (state.pointer && state.pointer.themes) || [];
  list.forEach((item) => {
    const img = el("img", { class: "theme-thumb", alt: "" });
    const card = el("button", { class: "theme-card", type: "button" },
      img,
      el("div", { class: "theme-name", text: themeName(item) }),
      el("div", { class: "theme-sub", text: themeSub(item) }));

    // 除「默认」外都可删除：内置的删了记 hidden，导入的整目录移除
    if (item.deletable) {
      const del = el("span", {
        class: "theme-del",
        role: "button",
        tabindex: "0",
        title: t(DICT.themeDelete),
        "aria-label": t(DICT.themeDelete),
        text: "✕",
      });
      const fire = (e) => {
        e.preventDefault();
        e.stopPropagation();
        removeTheme(item);
      };
      del.addEventListener("click", fire);
      del.addEventListener("keydown", (e) => {
        if (e.key === "Enter" || e.key === " ") { fire(e); }
      });
      card.append(del);
    }

    // 点卡片先展开整套指针，应用放在弹层里确认，避免误触换掉系统光标
    card.addEventListener("click", () => openPointerSheet(item.id));
    refs.themeCards.push({ id: item.id, card, img });
    grid.append(card);

    themeThumb(item.id).then((thumb) => {
      if (thumb) { img.src = thumb; }
    });
  });
}

function applyPointerState(next) {
  state.pointer = next;
  renderThemeGrid();
  syncPointerRows();
}

async function removeTheme(item) {
  if (refs.pointerBusy) { return; }
  const name = themeName(item);
  const text = item.builtin
    ? (en
      ? `Delete the built-in theme “${name}”? You can add it back with Restore built-in themes.`
      : `删除内置主题「${name}」？之后可以用「恢复内置主题」加回来。`)
    : (en
      ? `Delete “${name}”? Its cursor files are removed from this PC.`
      : `删除「${name}」？指针文件会从本机移除，之后可以重新导入。`);
  if (!await confirmModal(text, t(DICT.themeDelete))) { return; }

  refs.pointerBusy = true;
  showFeedback(refs.pointerFeedback, "");
  try {
    const next = await bridgeCall("pointer.delete", { id: item.id });
    THEME_THUMBS.delete(item.id);
    THEME_PREVIEWS.delete(item.id);
    applyPointerState(next);
    showFeedback(refs.pointerFeedback, en ? `Deleted “${name}”` : `已删除「${name}」`, "ok");
  } catch (ex) {
    showFeedback(refs.pointerFeedback, ex.message, "err");
  } finally {
    refs.pointerBusy = false;
    syncPointerRows();
  }
}

async function importTheme(kind) {
  if (refs.pointerBusy) { return; }
  refs.pointerBusy = true;
  showFeedback(refs.pointerFeedback, "");
  try {
    const res = await bridgeCall("pointer.import", { kind }, 0);   // 弹窗选择可能很久，不设超时
    if (res && res.canceled) { return; }
    clearThemeArt();
    applyPointerState(res.state);
    const item = (res.state.themes || []).find((x) => x.id === res.id);
    const name = item ? themeName(item) : res.id;
    showFeedback(
      refs.pointerFeedback,
      en ? `Imported “${name}”: ${res.roles} cursors` : `已导入「${name}」：${res.roles} 个指针`,
      "ok");
  } catch (ex) {
    showFeedback(refs.pointerFeedback, ex.message, "err");
  } finally {
    refs.pointerBusy = false;
    syncPointerRows();
  }
}

async function restoreBuiltinThemes() {
  if (refs.pointerBusy) { return; }
  refs.pointerBusy = true;
  showFeedback(refs.pointerFeedback, "");
  try {
    const next = await bridgeCall("pointer.restore");
    clearThemeArt();
    applyPointerState(next);
    showFeedback(refs.pointerFeedback, t(DICT.themeRestored), "ok");
  } catch (ex) {
    showFeedback(refs.pointerFeedback, ex.message, "err");
  } finally {
    refs.pointerBusy = false;
    syncPointerRows();
  }
}

function syncPointerRows() {
  const p = state.pointer || {};
  refs.shakeToggle.set(p.shakeEnlarge);
  (refs.themeCards || []).forEach(({ id, card }) => {
    const active = id === p.theme;
    card.classList.toggle("active", active);
    card.disabled = !!refs.pointerBusy;
    card.setAttribute("aria-pressed", active ? "true" : "false");
  });
  if (refs.scaleRange) {
    const custom = !!p.theme && p.theme !== "system";
    const scaleEnabled = custom && !refs.pointerBusy;
    refs.scaleRange.value = p.scale || 100;
    refs.scaleValue.textContent = (p.scale || 100) + "%";
    refs.scaleRange.disabled = !scaleEnabled;
    refs.scaleRange.setAttribute("aria-label", t(DICT.sizeLabel));
    refs.scaleRange.setAttribute("aria-disabled", scaleEnabled ? "false" : "true");
    refs.scaleValue.classList.toggle("disabled", !custom);
    refs.scaleNote.classList.toggle("disabled", !custom);
  }
}

/* ---------------- 关于页 ---------------- */

function buildAboutPage(page) {
  page.append(el("div", { class: "page-heading" },
    el("h1", { text: t(DICT.aboutH) }),
    el("p", { text: t(DICT.aboutSub) })));

  const card = makeCard(DICT.versionCard);
  const kv = (k, v) => el("div", { class: "kv" }, el("div", { class: "k", text: t(k) }), el("div", { class: "v", text: v }));
  card.append(
    kv(DICT.kVersion, state.version),
    kv(DICT.kRuntime, t(DICT.vRuntime)),
    kv(DICT.kPorts, "TCP " + state.tcpPort + " / " + (state.tcpPort + 1)),
    kv(DICT.kSettings, "%LOCALAPPDATA%\\Microsoft\\PowerToys\\MouseWithoutBorders"));
  page.append(card);

  page.append(el("div", { class: "about-actions" },
    el("button", { class: "btn", text: t(DICT.openLogs), onclick: () => bridgeCall("logs.open") }),
    el("button", { class: "btn", text: t(DICT.advanced), onclick: () => bridgeCall("legacy.open") }),
    el("button", {
      class: "btn",
      text: t(DICT.quitBtn),
      onclick: async () => {
        if (await confirmModal(t(DICT.quitConfirm))) { bridgeCall("quit"); }
      },
    })));

  page.append(makeCard(DICT.creditsCard, DICT.creditsText));
}

/* ---------------- 状态刷新 ---------------- */

function statusText() {
  if (!status) { return { pill: "…", cls: "muted", line: "" }; }
  const connected = status.connected || 0;
  const configured = status.configured || 0;
  if (connected > 0) {
    const text = t(DICT.stConnected) + connected + t(DICT.stConnectedTail) + (status.firstName || "");
    return { pill: connected + t(DICT.pillMachines), cls: "ok", line: text };
  }
  if (status.pendingActive) {
    return { pill: t(DICT.pillConnecting), cls: "busy", line: t(DICT.stConnectingFull) + status.pendingTarget + "…" };
  }
  if (configured > 0) {
    return { pill: t(DICT.pillWaiting), cls: "muted", line: t(DICT.stWaiting) + configured + t(DICT.stWaitingTail) };
  }
  return { pill: t(DICT.pillIdle), cls: "muted", line: t(DICT.stNone) };
}

function onStatusPush(data) {
  status = data;
  const pill = document.getElementById("statusPill");
  const s = statusText();
  pill.className = "pill " + s.cls;
  document.getElementById("statusPillText").textContent = s.pill;

  if (refs.connectionState) { refs.connectionState.textContent = s.line; }

  if (refs.phoneDiscovery) {
    refs.phoneDiscovery.textContent = status.discoveryOn
      ? t(DICT.phoneDiscoveryOn) + status.udpPort
      : t(DICT.phoneDiscoveryOff);
    refs.phoneDiscovery.style.color = status.discoveryOn ? "var(--success)" : "var(--text-2)";
  }
  if (refs.phoneList) {
    const phones = status.phones || [];
    refs.phoneList.textContent = phones.length === 0
      ? t(DICT.phoneListNone)
      : t(DICT.phoneList) + phones.map((p) => p.name + "（" + p.address + "）").join("，");
  }

  // 布局页正在展示且输入框未被用户改过（没有未应用草稿）时，手机自动加入/退出矩阵后自动刷新格子。
  if (refs.slotInputs && refs.slotInputs.length === 4) {
    const dirty = refs.slotInputs.some((input, i) => (input.value || "").trim() !== (state.matrix[i] || "").trim());
    if (!dirty) { reloadLayout(); }
  }
}

/* ---------------- 标题栏与快捷键 ---------------- */

function setupChrome() {
  const drag = document.getElementById("dragRegion");
  drag.addEventListener("mousedown", (e) => {
    if (e.button === 0) { bridgeFire("window.drag"); }
  });

  document.querySelectorAll(".rs").forEach((strip) => {
    strip.addEventListener("mousedown", (e) => {
      if (e.button === 0) {
        e.preventDefault();
        bridgeFire("window.resize", { edge: strip.dataset.edge });
      }
    });
  });

  document.getElementById("minBtn").addEventListener("click", () => bridgeFire("window.min"));
  document.getElementById("closeBtn").addEventListener("click", () => bridgeFire("window.close"));
  document.getElementById("langBtn").addEventListener("click", async () => {
    // 与旧界面一致：按当前生效语言直接 zh↔en 切换（pref=system 时按实际显示语言算）。
    // 原地重渲染，不整页 reload——切换瞬时完成。
    // 注意先同步 state.pref 再 applyPref：applyPref 读的是 state.pref，
    // 不同步的话新偏好会被旧值覆盖，界面永远切不过去。
    const next = en ? "zh" : "en";
    try {
      const data = await bridgeCall("lang.set", { pref: next });
      state.pref = data.pref;
      applyPref();
      applyStaticTexts();
      renderAllPages();
      if (status) { onStatusPush(status); }
    } catch (ex) {
      // 重渲染失败时必须显形，否则表现为"只换了边栏、内容没动"的无声故障。
      const label = document.getElementById("versionLabel");
      if (label) { label.textContent = "切换失败: " + (ex && ex.message ? ex.message : ex); }
    }
  });

  document.querySelectorAll("#navGroup .nav-item").forEach((btn) => {
    btn.addEventListener("click", () => selectPage(btn.dataset.page));
  });
  document.getElementById("legacyBtn").addEventListener("click", () => bridgeCall("legacy.open"));

  window.addEventListener("keydown", (e) => {
    if (e.key === "F5" || (e.ctrlKey && e.key.toLowerCase() === "r")) {
      e.preventDefault();
      bridgeCall("reload");
    } else if (e.ctrlKey && e.shiftKey && e.key.toLowerCase() === "i") {
      e.preventDefault();
      bridgeCall("devtools");
    }
  });
}

/* ---------------- 页面渲染 ---------------- */

// 清空并重建 5 个页面。语言切换时原地调用（不整页 reload），瞬时完成。
// 必须先清空：build 函数都是 append 语义，不清空会把新语言内容追加到
// 旧内容下方——表现为"边栏切了、内容没切"。
// 标题栏/侧栏/缩放热区的监听在 setupChrome 绑定一次，不随重建重复。
function renderAllPages() {
  for (const id of ["connect", "layout", "options", "pointer", "about"]) {
    document.getElementById("page-" + id).textContent = "";
  }
  buildConnectPage(document.getElementById("page-connect"));
  buildLayoutPage(document.getElementById("page-layout"));
  buildOptionsPage(document.getElementById("page-options"));
  buildPointerPage(document.getElementById("page-pointer"));
  buildAboutPage(document.getElementById("page-about"));
}

/* ---------------- 启动 ---------------- */

let bootDismissed = false;

// 首帧渲染完成后撤掉内联加载层，并通知宿主移除原生启动遮罩。
// 双 rAF：等浏览器把刚建好的 DOM 真正合成一帧，避免淡出后露出空白内容区。
function dismissBoot() {
  if (bootDismissed) { return; }
  bootDismissed = true;

  const el = document.getElementById("boot");
  if (el) {
    el.classList.add("hide");
    setTimeout(() => el.remove(), 240);
  }

  bridgeFire("ui.ready");
}

async function init() {
  applyPref();
  if (!window.chrome || !window.chrome.webview) {
    dismissBoot();
    document.body.textContent = "此页面需要在无界鼠标宿主窗口中打开。";
    return;
  }

  state = await bridgeCall("state");
  // 必须重算：state.pref 才是真实偏好（可能不是 system），否则页面
  // 永远按"跟随系统"渲染，语言切换写盘成功但界面纹丝不动。
  applyPref();
  applyTheme();
  applyStaticTexts();
  setupChrome();
  selectPage("connect");

  renderAllPages();

  // 骨架与控件已同步建完，先让首帧上屏并撤加载层；状态轮询数据稍后填充，
  // 不必让用户对着转圈等 status 桥往返。
  requestAnimationFrame(() => requestAnimationFrame(dismissBoot));

  status = await bridgeCall("status");
  onStatusPush(status);
}

init().catch((ex) => {
  // 先通知宿主撤掉原生遮罩，否则 body 错误文案会被原生层一直盖到超时。
  dismissBoot();
  document.body.textContent = "加载失败：" + ex.message;
});
