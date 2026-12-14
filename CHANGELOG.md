# 更新日志

最新版本放在最前面。发布新版本时，在顶部增加版本段落，同时提高版本号和 versionCode；更新内容使用 Markdown 编写，小节标题使用三级标题。

## 1.0.65
versionCode: 10065

- 修复 1.0.64 general 模式把 QQ 与数字身份登录打断的回归。根因：`noteCloneResolver()` 对所有 resolver 都记来源并钉选 cached calling relation；但 QQ 走 `resultTo` 回跳、`cn.cyberIdentity.certification` 走 `IIdentityCredentialStore` HAL，两者的回调不需要（也不能）被改写 userId，钉选后回调链断裂，登录失败。
- 修复：`ProfileRouting.noteCloneResolver()` 收窄为只对 1.0.63 的 `LEGACY_SSO_AIMS`（微信 + 支付宝——真正需要「新 Intent 无 resultTo」回调钉选的 SDK）钉选；QQ/数字身份/其它包完全不写 relation。通用弹选择器、例外包名、清除全部默认选择三项能力全部保留。
- 模式语义校正：general＝通用弹窗 + 微信/支付宝来源钉选；compat＝关闭来源钉选（QQ/数字身份回跳更稳）。按钮文案同步更新。
- 守卫：`test_general_resolver.py` 新增 `test_pin_is_limited_to_sso_sdks`，禁止 QQ/数字身份包名进入钉选集合；支付宝守卫同步新口径。
- 保留 1.0.64 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.64.zip`。

## 1.0.64
versionCode: 10064

- 通用选择器模式：不再逐应用加白名单。分身应用跨空间调用默认弹出 MiApp 实例选择器，并把 `目标包@调用包 -> 来源分身` 钉回发起方，避免 SDK 回调落到 u0；`ProfileRouting.directAllowed()` 只保留系统级例外（MIUI 授权、gamecenter/xmsf、微博 action、微信入口 Activity、隐藏应用）。
- 主页「分身空间设置」新增三个设置项：① 通用/兼容模式切换——兼容模式回到 1.0.63 仅微信/支付宝钉选来源的行为，可随时回退；② 选择器例外包名——逗号分隔，命中的包在通用模式下仍直接启动、不弹选择器；③ 清除全部默认选择——从微信/QQ 扩展到所有 `pkg|activity` saved choice 与 MIUI askType。
- 持久化新增 `resolverMode` / `resolverExceptions` / `clearAllResolverDefaults`，由 `MiAppOptions` 统一管理；新增 RPC `set-resolver-mode` / `set-resolver-exceptions` / `clear-all-resolver-defaults`；SecurityCore 广播即时消费清除 token，resolver 入口保留兜底。
- 保留 1.0.63 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.63.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v64-general-mode-20261202-222624/`。

## 1.0.63
versionCode: 10063

- 分身淘宝使用支付宝登录改为弹出 MiApp 实例选择器。根因：`ProfileRouting.directAllowed()` 把 `com.eg.android.AlipayGphone` 白名单直连，clone caller 分支在 `showResolver()` 前直接返回，所以不弹选择器；1.0.62 的微信/QQ 清除链与它无关。
- 实现：从 `directAllowed()` 移除支付宝包；把支付宝与微信一起纳入 `SSO_PENDING_AIMS`，resolver 选中实例后继续用 `putCachedCallingRelation` 把 source user 钉回发起登录的分身，避免支付宝回调落到 u0。守卫测试覆盖白名单移除、支付宝待钉选关系与 hook 日志。
- 保留 1.0.62 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.62.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v63-alipay-chooser-20261202-220310/`。
- 真机复测：用户确认「能弹了，也能登录」；当时反馈的「黑屏」经截图与 `mWakefulness=Awake` 核实为支付宝登录后的安全校验/过渡页面，并非系统黑屏。

## 1.0.62
versionCode: 10062

- 修复手动清除按钮“写了 token 但不生效”：1.0.60 把 token 消费放在选择器弹起时；分身拼多多登录本身不弹选择器，导致 token 一直挂起、微信 saved key 没被清。现在 SecurityCore 进程在 Application 启动时注册清除广播，主页按钮拿到 token 后直接广播过去，立即清微信/QQ saved key 与 askType；resolver 入口的兜底消费保留。
- 保留 1.0.61 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.61.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v62-clear-immediate/`。

## 1.0.61
versionCode: 10061

- 主页 UI 间距调整：「分身空间设置」里的启动/清除按钮，以及「手势命令 → 参数化命令」里的空间/应用/操作选择行，统一增加 8dp 垂直间距，不再紧贴。纯布局变更，功能逻辑不变。
- 保留 1.0.60 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.60.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v61-card-spacing/`。

## 1.0.60
versionCode: 10060

- 新增「清除微信/QQ默认选择（下次重新询问）」主页按钮。根因：`SecurityUi.chooser()` 会按 `包名|类名` 读取 `miapp_xspace_defaults` 或 MIUI `MiuiSettings$XSpace.getAskType()`，命中后直接启动分身、不弹选择器；原来的「默认打开应用 → 每次询问」只清 `包名|*`，清不掉 `WXEntryActivity` / `UIEntryStub` 这类具体 key。现在按钮经 system_server 写入递增 token，SecurityCore resolver 入口在下一次登录前消费 token，清除微信/QQ相关 saved key 并把对应 askType 重置为「每次询问」。
- 保留 1.0.59 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.59.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v60-clear-login-defaults/`。

## 1.0.59
versionCode: 10059

- 修复「禁用空间 + 关闭开机自启后，重启手机空间又显示在运行」。根因：HyperOS 开机会自行 startProfile CLONE 分身，而原来的「禁用」只做了 `stopUser`、没有持久化任何「期望保持关闭」的意图；`boot-spaces` 对自启关的空间只是跳过、不会主动纠正系统拉起。修复：① 新增 `MiAppOptions.spaceState.<id>=disabled` 持久化显式禁用意图（启用/删除空间时清除）；② 新增 `BootPolicy` 统一决策表（自启开=BOOT；自启关+显式禁用=KEEP_OFF；仅自启关=LEAVE_ALONE），CLI 与 system_server 两条 `boot-spaces` 路径共用；KEEP_OFF 时主动 `stopUser(id,true,null)`；③ RPC 版 `boot-spaces` 补上原来缺失的自启检查，与 CLI 对齐；④ `service.sh` 开机执行两次 `boot-spaces`（间隔 12s），覆盖 ROM 在 boot_completed 之后才拉起分身的时序。
- 新增 `ci/BootPolicyTest.java` 覆盖决策表四种组合，纳入 `check_modern.py`。
- 保留 1.0.58 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.58.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v59-disabled-persist/`。

## 1.0.58
versionCode: 10058

- 软件内空间管理卡片新增每空间自启状态徽标（自启开/自启关）。为保证准确，后端 `list-spaces` 直接返回权威 `autoBoot` 数组（读 `MiAppOptions.autoBootSpace(id)`，与开机 `boot-spaces` 同一个判定源），前端卡片与长按菜单都改用它，不再依赖只在初始化异步加载一次的 options 缓存（原来可能因竞态/外部改动而过期）。长按菜单文字随状态切换：开启时显示「关闭开机自启」，关闭时显示「开启开机自启」；切换后立即刷新卡片徽标。
- 软件内删除空间确认弹窗由原生 AlertDialog 改为 Miuix 风格自定义卡片（危险色 WARN 图标 + 标题 + 说明 + 取消/删除胶囊按钮），与长按菜单视觉统一。
- 保留 1.0.57 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.57.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v58-spaces-autoboot-ui/`。

## 1.0.57
versionCode: 10057

- 减弱浮窗应用管理「冻结/解冻/启动/卸载」后的闪烁：原 `batchApp` 完成后调用整页 `render()`，会拆掉全部子视图、`miniIconViews.clear()` 导致图标重绘和滚动归零。改为增量刷新——给应用卡片和 footer 打 tag，动作成功后只更新受影响卡片的状态标签/选中背景，卸载只移除单个卡片并同步内存快照，保留滚动位置和图标缓存。
- 浮窗空间管理右上角新增「＋」按钮：点击弹出空间管理弹窗，列出除机主外的所有空间（名称/ID/状态），模块自有空间每行带删除按钮，删除走行内二次确认后调 `set-space-state remove-space`；底部「＋ 新建空间」卡片调新增的 `create-space` 后端 RPC（自动分配下一个空闲 CLONE 槽位、创建空工作空间并启动，不安装应用）。弹窗用 PopupWindow 锚定浮窗根 view，规避 application context 的 AlertDialog token 问题；VecIcon 新增 PLUS 图标。
- 保留 1.0.56 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.56.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v57-mini-flicker-spacemgr/`。

## 1.0.56
versionCode: 10056

- 修复浮窗应用管理搜索结果长按「添加到其他空间」点了不弹空间列表：`showAddToSpaceDialog` 原用 `AlertDialog.Builder(applicationContext)`，悬浮窗 overlay 没有有效 window token，对话框弹不出来。改为与长按菜单同样的 `PopupWindow`，锚定在被长按的应用卡片上弹出空间列表，点空格后 dismiss 菜单；数据链（instances/list-spaces/add-to-space）不变。
- 浮窗应用卡片副标签改为冻结状态优先：`frz` 为 true 显示橙色「已冻结」，未冻结的多开应用显示「多开」，其余显示绿色「已启用」；原来「多开」优先级最高会把冻结状态盖掉，导致看不出哪个应用被冻结。
- 保留 1.0.55 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.55.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v56-mini-addspace-frozen/`。

## 1.0.55
versionCode: 10055

- 修复空间重命名后「主名被吞进副标、看起来全变成副标」：`listSpaces()` 原先把显示名按 user id 现场拼成 `分身 X（系统用户名）`，主名并非持久化；`rename-space` 写进去的完整名字下次又被套进括号。现在重命名会把用户输入的完整显示名（`主名（副标）`）单独存到 options 的 `spaceName.<userId>`，列表优先读取该显示名，只有从未重命名的空间才继续用动态兜底名。系统用户名仍同步写入，系统设置里的名称也一致。
- 保留 1.0.54 的主名/副标双输入框、浮窗内联重命名、每空间独立开机自启、空间胶囊选中居中。不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.54.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v55-rename-displayname/`。

## 1.0.54
versionCode: 10054

- 重命名控件扩展为「空间名称 + 副标」双输入框：浮窗内联面板与软件内 Miuix 弹窗都支持分别修改主名和副标，保存时拼回 `主名（副标）`（副标留空则只保存主名）；打开时按现有 `（...）` 自动拆分回填。主名为空时拒绝保存。
- 保留 1.0.53 的浮窗内联重命名（修复 AlertDialog 无 window token 导致浮窗消失）、1.0.52 的每空间独立开机自启与空间胶囊选中居中。不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.53.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v54-rename-main-sub/`。

## 1.0.53
versionCode: 10053

- 修正 1.0.52 对浮窗重命名按钮的误判：底部三个胶囊恢复完全等宽等高；真正的问题是重命名用了 application context 的 `AlertDialog`，在悬浮窗上没有有效 window token，输入框弹不出来反而让卡片消失。改为与搜索框一致的浮窗内联重命名面板（tab 下方插入输入框 + 取消/保存，复用 IME 附着方式），选中空间后点击重命名现在直接弹出输入框并聚焦键盘。
- 保留 1.0.52 的每空间独立开机自启、空间胶囊选中居中；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.52.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v52-autoboot-rename-center/`。

## 1.0.52
versionCode: 10052

- 「分身空间设置」移除全局自动启动开关；改为在空间管理卡片长按菜单里，对非机主空间单独设置「开启/关闭开机自启」。设置写入共享 options 文件的 `autoBoot.<userId>`，开机 `boot-spaces` 按每个空间自己的开关决定是否启动/解锁；旧的全局 `autoBoot` 降级为未单独设置空间的默认值，兼容旧配置。
- 浮窗空间管理底部「重命名」按钮加大（44dp 高、更宽胶囊、更大点击区域），并让按钮/底栏始终消费点击事件；即使未选中空间也不会误触到外层蒙层导致浮窗关闭。
- 浮窗应用管理顶部空间胶囊栏：进入应用页或点击切换空间后，自动把选中的空间胶囊平滑滚动到可见区域中央。
- 保留 1.0.51 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.51.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v52-autoboot-rename-center/`。

## 1.0.51
versionCode: 10051

- 浮窗空间管理改为 3 列网格布局，与应用管理的应用卡片风格/尺寸一致：空间图标 + 主名 + 下方小字副标（应用2 / MiApp XSpace 999）+ 状态徽章，未解锁空间带「解锁」小按钮；选中态仍为局部更新不整页重建，底部 启用/禁用/重命名 操作栏保持。
- 主界面空间管理移除行内独立的「禁用/启用」「删除」按钮，改到长按菜单：Miuix 菜单含 重命名 / 启用禁用 / 删除（仅模块自有空间）/ 取消；点击行仍进入该空间应用管理二级页。
- 保留 1.0.50 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.50.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v51-grid-menu/`。

## 1.0.50
versionCode: 10050

- 手势命令卡片应用选择器重做：过滤系统应用、只显示手动多开应用；显示真实应用图标（后台 AppIcons 预取、占位→增量刷新）；列表可滚动、带搜索框。选择主空间时应用为必选且弹搜索式选择器（主空间禁止生成启用/禁用/切换命令，避免误伤机主空间）。
- 主界面空间管理重命名弹窗改为 Miuix 风格自定义弹窗（圆角面板 + 主题输入框 + 胶囊按钮），不再用系统 AlertDialog。
- 空间管理布局调整：主界面与浮窗都把空间名后的括号副标（应用2 / MiApp XSpace 999 等）拆成空间名下方的小字副标，运行状态统一放到空间卡片右侧徽章。
- 浮窗空间管理底部新增「重命名」按钮（选中单个空间时可点，复用 rename-space RPC）。
- 修复浮窗闪烁：空间卡选中改为局部更新选中态，应用管理切换空间只重建应用区（pinned chips + 网格），不再整页 render 重建 header/tabs。
- 修复浮窗点击震动无效：Manifest 补 VIBRATE 权限；震动改用 30ms one-shot 并直接遍历所有 Vibrator 触发（原来 EFFECT_TICK + application context 在 HyperOS 上无感）。
- 修复浮窗背景与描边圆角不一致：round() 改用真实显示密度（原固定 2x 在小米 13 Ultra 高密度设备上比 blur/outline 圆角小）。
- 保留 1.0.49 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.49.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v50-polish/`。

## 1.0.49
versionCode: 10049

- 新增「手势命令」卡片（位于主页「关于与说明」上方）：给出呼出浮窗命令的一键复制；并提供参数化命令生成器——空间选择器（所有空间，后台 list-spaces）、应用选择器（所选空间全部应用，后台 list-space-packages）、操作类型选择器，选完自动拼接命令并可一键复制。未选应用时操作为空间级 启用/禁用/切换；选了应用时为应用级 启动/冻结/解冻/卸载。命令用真实 user id 与包名，UI 仍显示友好空间名/应用名。
- 扩展 `SpaceManageMiniReceiver` 支持三种 shell 模式：`mode=toggle` 呼出浮窗（原样兼容）、`mode=space --es action enable|disable|toggle --ei user <id>` 空间操作、`mode=app --es action launch|freeze|unfreeze|uninstall --ei user <id> --es pkg <包名>` 应用操作；空间/应用操作走子线程 + goAsync 避免广播超时，结果写回 setResultData 便于 adb 调试。
- 后端 `set-space-state` 新增 `toggle`：按 isUserRunning 判断当前状态，委托完整 enable/disable 路径（含 Android 17 缓存统一挑战解锁重放）。
- 保留 1.0.48 全部能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.48.zip`，备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v49-cmdcard/`。

## 1.0.48
versionCode: 10048

- 「只看多开应用」过滤状态持久化：主界面与浮窗分别记忆上次选择（`miapp_ui` SharedPreferences），下次启动/再次打开浮窗仍保持过滤状态；再次点击才切换。
- 主界面空间管理长按空间行可重命名：新增 system_server `rename-space` RPC（`IUserManager.setUserName`），弹出原生输入框校验后保存并刷新列表；机主空间不允许重命名。
- 浮窗应用长按菜单收敛：仅主空间搜索结果显示「添加到其他空间」（空间列表与软件内一致，复用 instances/list-spaces/add-to-space）；分身空间内的应用只保留启动/冻结（解冻）/卸载。
- 系统分身（999）启用/禁用：浮窗空间管理此前把 `owned=false` 直接当成不可选，导致 999 无法勾选启停；现在仅把删除限定为模块自有空间，999 与模块分身一样可启用/禁用（后端 set-space-state 本就支持 999，startProfile+缓存解锁/stopUser force）。
- 保留 1.0.47 顶部搜索/过滤、主空间搜索、999 过滤与免选择器启动等能力；不改 cebian，不恢复 998。回退包：`dist/MiAppXSpace-1.0.47.zip`。

## 1.0.47
versionCode: 10047

- 修复系统分身（999）应用管理：「只看多开」改为显示该空间的非系统应用（999 没有模块所有权键），不再点开后空白；启动仍走显式组件 Binder，但在发起前清除 `Intent.mExtendedFlags` 第 2 位（MIUI XSpaceResolveActivity 的触发位，小云同款做法），不再弹「请选择要使用的应用」面板。
- 浮窗应用管理重排：搜索/过滤两个小图标移到卡片**顶部右上角**，去掉 X 关闭按钮（仍可点外部关闭），空间胶囊移除机主空间（只保留分身），减少加载量。
- 浮窗搜索改为**只搜索机主空间应用**：点搜索后才按需拉取主空间应用列表并分批取图标，结果在下方网格实时显示，不会混入其他分身；关闭搜索框会清空输入并回到当前分身列表。
- 浮窗应用长按改为完整菜单：启动 / 冻结（解冻）/ 卸载 / 添加到其他空间；主空间搜索结果的冻结/卸载会提示只读，启动与添加到其他空间可用。PopupWindow 挂在浮窗视图 token 上，不会导致卡片消失。
- 保留 1.0.46 的主空间/图标加载优化、1.0.42 浮窗禁用=关闭空间、1.0.37 缓存统一挑战重放及微信/QQ 登录链；不改 cebian，不恢复 998。回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v41-overlay-top-search/`。

## 1.0.46
versionCode: 10046

- 主空间大量应用加载提速：`list-space-packages` 返回后先渲染列表（缓存/占位图标），不再等全部图标；图标按「当前搜索/过滤命中优先」排成 40 个一批，每批完成只更新已渲染的 ImageView，不重建网格。system_server 侧按 userId 缓存 `pkg -> ApplicationInfo` 索引（30 秒，安装/删除到分身时主动失效），避免每批重复全量 `getInstalledPackages`；已缓存图标直接跳过 RPC。主界面与浮窗同享。
- 修正「只看多开应用」语义：改为只显示用户在**当前空间**手动多开的应用（`app.<id>.<pkg>` 所有权键），并强制排除系统应用；MIUI/系统预置自动克隆的应用不再被误判为多开。主界面与浮窗过滤、应用卡片「多开」角标统一使用新判定。
- 浮窗应用管理交互重做：右上角两个小图标（搜索/过滤）；点搜索在卡片内展开输入框并立即聚焦弹出键盘，不再用无窗口 token 的 AlertDialog（此前会关闭浮窗且键盘不弹），输入即时本地过滤；点过滤图标直接变色切换。进入应用管理立刻显示列表，图标分批增量出现。搜索状态下切换空间/页签会自动收起输入框但保留关键词。
- 保留 1.0.45 的后端 `app-icons` 分批 RPC 与真实图标方案、1.0.42 浮窗禁用=关闭工作空间、1.0.37 缓存统一挑战重放及已修好的微信/QQ 登录链；不改 cebian，不恢复 998。回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v40-perf-ui/`。

## 1.0.45
versionCode: 10045

- 根治应用图标不显示：根因是 app 进程运行在机主 user 0，分身应用（如 998/999）被冻结后 owner PM 不可见，`getApplicationInfo/getApplicationIcon(pkg)` 均抛 `NameNotFoundException`；普通 app 进程又无权列举 `/data/app`。借鉴小云多开反编译结论：在 system_server 内用 `getInstalledPackages(MATCH_ALL, userId)` 一次性收集目标的 `ApplicationInfo`，再 `ApplicationInfo.loadIcon(realPackageManager)`（`ActivityThread.currentActivityThread().getApplication().getPackageManager()`，不能用裸 `IPackageManager` Binder 代理）解析真实图标。新增后端 `app-icons` 分批 RPC（每批 40 包、96px）、app 端 `AppIcons` LRU 缓存（2048）后台预热，UI 线程只 O(1) 命中；后端 `list-space-packages` 不再回传 `icons`，避免大 Binder 事务。真机验证 998 为 20/20、999 为 24/24 真实图标、零 MISS。
- 修复主界面应用网格数组竞态崩溃：真机日志 `ArrayIndexOutOfBoundsException: length=20; index=974`。根因是 `loadApps` 在后台线程写成员数组、`renderAppGrid` 在 UI 线程读，两次加载交错导致索引越界。改为一次性不可变快照 `AppListSnapshot` + generation token，旧加载结果直接丢弃，渲染只读快照。
- 主界面与浮窗应用管理新增「只看多开应用」过滤按钮（仅非主空间显示）：后端 `list-space-packages` 一次性返回 `multi` 布尔数组（owner/stock/clone 归属计数，单次扫描无逐包 IPC），点击后本地过滤，不重复请求。
- 浮窗应用管理纳入主空间（id=0）；新增悬浮搜索按钮（独立 Dialog 输入，规避 overlay 内嵌 EditText 的 IME 焦点争夺）与「只看多开」胶囊；应用长按菜单支持「添加到其他分身」（复用 add-to-space RPC）；应用卡片对多开应用显示「多开」角标。
- 大量应用加载优化：图标后端分批 RPC + app 端 LRU 缓存 + 后台预热；过滤/搜索全部本地执行；后端归属计数一次构建。保留 1.0.44 主空间 MATCH_ALL、搜索框、Miuix 菜单、添加到分身等能力；不改 cebian，不恢复 998。回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v38-icons-filter/`、`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v39-clean-build/`。

## 1.0.44
versionCode: 10044

- 修复主界面与浮窗应用网格不显示真实图标：根因是 `IPackageManager` 上 `getApplicationIcon(String,int)`/`getApplicationIcon(String)` 并非所有 ROM 都存在。改为优先调用 Binder 稳定签名 `getApplicationIcon(ApplicationInfo)`，并把目标 user 的 `ApplicationInfo` 直接传入；仍失败才依次尝试 String/uid 与 String 签名，最后回退内置矢量图标。
- 修复主空间应用列表可能为空：`list-space-packages` 由 `getInstalledPackages(0,userId)` 改用 `MATCH_ALL` 标志，保留被冻结/禁用与机主空间应用，状态仍用 `getApplicationEnabledSetting` 精确判定。
- 主界面二级应用管理新增「搜索应用名称 / 包名」输入框，基于已加载数据本地实时过滤，不重复走 RPC。
- 应用长按/点击菜单改为 Miuix 风格自定义弹层：圆角分组面板、彩色图标容器、主标题+副标题、语义色与独立取消项，不再使用系统 `AlertDialog.setItems`。
- 菜单新增「添加到其他分身」：后台读取 `instances` 与 `list-spaces`，列出模块自有且当前未安装该应用的 CLONE 空间；复用 system_server `installExistingPackageAsUser` 新增显式 `add-to-space` RPC（不自动选择下一个空位），支持机主空间应用一键装入指定分身。
- 保留 1.0.43 网格布局、1.0.42 浮窗禁用=关闭空间、1.0.41 冻结应用启动/模糊/振动；不改 cebian，不恢复 998。回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v37-icons-search-add/`。

## 1.0.43
versionCode: 10043

- 主界面空间管理把「启用 / 禁用」合并为一个状态按钮：状态含「已禁用」时显示「启用」并执行 `enable`，否则显示「禁用」并执行 `disable`（真正 `stopUser` 关闭工作空间）；空间不存在时按钮禁用。删除按钮保持独立。
- 主界面二级应用管理改为 4 列网格并显示真实应用图标；「启动 / 启用（冻结应用自动解冻）」「冻结 / 解冻」「卸载」移入点击/长按菜单，卡片不再堆三个按钮；图标由 system_server `IPackageManager.getApplicationIcon` 取回并缓存为 Bitmap 传给 UI，失败回退内置矢量图标。
- 浮窗应用管理改为 3 列网格并显示应用图标；原本在主线程同步取 `list-spaces` 的调用与 `list-space-packages` 合并到同一个后台线程，一次 post 完成 selector + 网格重建；图标在 system_server 按 `userId:pkg` 同步 LinkedHashMap LRU 缓存（上限 256、96px），减少重复解析与 IPC 体积。
- 二级页面适配 Android 13+ 系统返回手势：注册 `OnBackInvokedCallback`，边缘返回先回主页而不是直接关闭 Activity；低版本继续走 `onBackPressed()`，主页返回仍退出。
- 移除主界面「解锁 PIN」输入框与保存/清除按钮（1.0.37 起启用/解锁主链是缓存统一挑战重放，PIN 仅为旧 ROM 隐式兜底）；system_server 的 `MiAppOptions` 兜底与浮窗「解锁」RPC 保留，不影响其他功能。
- 保留 1.0.42 浮窗禁用=关闭空间、1.0.41 冻结应用一键启动/浮窗模糊振动/说明二级页；不改 cebian，不恢复 998。回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v36-grid-back-pin/`。

## 1.0.42
versionCode: 10042

- 浮窗「空间管理 → 禁用」改为主界面同义：真正关闭工作空间，调用 `set-space-state disable`（system_server `stopUser(id, true, null)`），不再只冻结应用；提示改为「已关闭工作空间 N 个空间」。列表状态随之由 `isUserRunning` 显示「已禁用」。
- 「启用」保持 1.0.38 路径：`set-space-state enable`（`startProfile` + 1.0.37 缓存统一挑战重放，保证 CE 解锁）后再 `set-space-freeze unfreeze` 兼容清理旧版残留的冻结应用状态；999 的 unfreeze 拒绝继续视为成功。
- 保留 1.0.41 的冻结应用一键启动、浮窗模糊/圆角/振动与说明二级页；不改 cebian，不恢复 998。回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v35-overlay-disable-space/`。

## 1.0.41
versionCode: 10041

- 修复冻结应用「启动/启用」无效：`space-package-action launch` 启动前先用 `getApplicationEnabledSetting` 判定真实冻结态（只认 DISABLED / DISABLED_USER），若冻结则先 `setApplicationEnabledSetting(ENABLED)` 再解析并启动；解析失败时按 `MATCH_DISABLED_COMPONENTS` 补一次，始终用显式 `setComponent()` 直接启动当前空间组件，不弹系统选择器。主界面冻结应用主按钮改显「启用」，成功提示标注「已自动解冻」；浮窗批量启动 toast 汇总自动解冻数量。
- 修复浮窗空间管理「禁用按钮无效」的反馈：1.0.35 起禁用=冻结应用且刻意不 stopUser（保 CE 密钥），但状态仍只看 `isUserRunning`，所以列表一直显示「运行中」。新增 `spaceFrozen(id)`：当某 CLONE 内所有非系统应用均为 DISABLED/DISABLED_USER 时，状态显示「已禁用（应用已冻结）」，主界面与浮窗都能立刻看到禁用结果。
- 浮窗视觉对齐 cebian 文件夹分组面板：卡片圆角 24dp→32dp；新增独立 backdrop，先画实色圆角兜底，再反射 `View.getViewRootImpl()` + `ViewRootImpl.createBackgroundBlurDrawable()` 设置 `setBlurRadius/setCornerRadius/setColor`（57dp 模糊、明暗主题 tint 对齐 cebian）；软件渲染/反射失败自动保留实色兜底，attach 后补一次 post 重试。
- 浮窗交互反馈：关闭、两个 tab、空间行、解锁、启用/禁用、空间胶囊、应用行、启动/冻结/卸载全部加短振动（VibratorManager/EFFECT_TICK，旧接口兜底，失败静默）。
- 主界面「关于模块 / 致谢 / 卸载说明 / 免责声明」合并为一个「关于与说明」卡片，点击后进入与空间应用管理共用的二级说明页展示四个板块。
- 保留 1.0.37 缓存统一挑战重放、1.0.38 Binder 启动、1.0.40 空间二级页与已修好的微信/QQ 登录链；不改 cebian，不恢复 998。回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v34-launch-blur-about/`。

## 1.0.40
versionCode: 10040

- 主界面导航改造：移除首页独立的「应用管理」卡片与空间 Spinner，改为点击「空间管理」里的任一空间行进入该空间的应用管理二级页面。根容器改 FrameLayout 承载主页/二级页两层，`card()` 支持指定父容器；二级页含返回按钮（右上角返回胶囊 + 实体返回键）、空间名标题、应用列表与刷新按钮，复用原有 `loadApps`/`addAppRow`/`appAction`（启动/冻结/解冻/卸载）逻辑。空间行加 chevron 点按提示。
- 全部 RPC 调用、线程与状态刷新逻辑不变；视觉层沿用 1.0.39 的 Miuix 风格。不改 cebian，不恢复 998。
- 回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v33-space-app-detail/`。

## 1.0.39
versionCode: 10039

- 主界面 UI 按 cebian Miuix 风格重做（纯原生 View 复刻，无 Compose/Miuix 依赖）：圆角分组卡片 + 语义色（对齐 cebian 的 primary/primaryContainer/surface/Container 明暗色板）、圆角图标容器、行式布局（图标+名称+彩色状态徽章+胶囊操作按钮）、胶囊化主/次按钮、顶部品牌标题栏、链接行带箭头。运行状态用绿/红/橙语义色徽章区分正常/异常/待定；空间状态徽章区分运行中（绿）/未解锁（橙）/已禁用·静默（灰红）；应用徽章区分已启用（绿）/已冻结（橙）。
- 为避免 vector drawable 资源依赖，新增内置 `VecIcon`：用 Canvas 绘制 apps/phone/tree/storage/play/block/lock/refresh/link/check/key/info/settings/warn/delete/chevron/heart 矢量图标并支持 tint。
- 全部业务逻辑、RPC 调用、线程与状态刷新逐字保留，仅重写视觉渲染层。不改 cebian，不恢复 998。
- 回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v32-ui-polish/`。

## 1.0.38
versionCode: 10038

- 浮窗「空间管理→启用」改走 1.0.37 已真机验证的启用路径：先 `set-space-state enable`（`startProfile` + `ILockSettings.tryUnlockWithCachedUnifiedChallenge` 重放，保证 running 且 CE 解锁），再 `set-space-freeze unfreeze` 恢复被冻结的应用。此前浮窗启用只调 `set-space-freeze unfreeze`，不含 startProfile/缓存重放，若分身被主界面 `stopUser` 清过 CE 密钥会停留在「已启用未解锁」。禁用仍保持 1.0.35 的 `set-space-freeze freeze`（不 stopUser、不清 CE 密钥）；系统分身 999 的 unfreeze 拒绝视为成功（enable 已让其 running/unlocked）。
- 修复应用管理「启动」在主界面与浮窗都报 `java.io.IOException: error=13, Permission denied`：该 RPC 在 system_server 内执行，SELinux 不允许 system_server exec `/system/bin/cmd`/`/system/bin/am`（ProcessBuilder → EACCES）。改为纯 Binder 实现：`IPackageManager.resolveIntent(MAIN/LAUNCHER)` 解析目标 Activity，`IActivityManager.startActivityAsUser` 在目标 user 启动；对 11 参数（无 callingFeatureId）与 12 参数签名做降级兼容，签名不符也不会阻断启动。新增回归覆盖解析与两种签名启动。
- 保留 1.0.37 的缓存统一挑战重放、1.0.36 的 `CloneUnlockHook`（兼容层）、已修好的微信/QQ 登录链；不改 cebian，不恢复 998。
- 回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v31-overlay-launch/`。

## 1.0.37
versionCode: 10037

- 根治 1.0.36 之后仍「已启用未解锁」：ROM 反编译确认 Android 17 上 `handleHookShouldUnlockProfile`（MIUI CloneProfileManagerService）在本机不存在、`isUserSecure()` 走 `getCredentialTypeInternal()`（SyntheticPasswordManager）而不再读 `lockscreen.password_type`，且强制 `isUserSecure=false` 会用 `createNone()` 解封统一锁屏 SP 并失败——所以 1.0.36 的元数据 hook 对解锁判定无效，不能作为修复。
- 改用真正能让统一锁屏 CLONE 解封的链路：`ILockSettings.tryUnlockWithCachedUnifiedChallenge(userId)`（系统开机解锁分身用的就是它，且 `stopUser` 不清这份缓存）。`set-space-state enable` 在 `startProfile` 后、`isUserUnlocked` 仍为 false 时重放该挑战；`boot()`（开机/新建空间）同样补一次；预设 PIN 降级为最后兜底。只对模块管理的 CLONE（900..999）重放，主空间 u0 与其它 id 一律不碰，Binder 缺失/失败安全降级为 false。
- 保留 1.0.36 的 `CloneUnlockHook`（`getLong`/guard，作为其它 ROM 的兼容层）、1.0.35 的 `set-space-freeze` 浮窗路径与已修好的微信/QQ 登录链；不改 cebian，不恢复 998。
- 回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v30-freeze-unify/`。

## 1.0.36
versionCode: 10036

- 移植小云/cebian 的 CLONE 工作空间免锁元数据 hook（最小范围）：system_server 新增 `CloneUnlockHook`，对 CLONE 用户（userId >= 10）在 `handleHookShouldUnlockProfile` 返回 false，并把 `LockSettingsService` / `LockSettingsStorage.getLong()` 读取的 `lockscreen.password_type`、`lockscreen.pattern_ever_chosen` 伪装为 0，使系统不再向分身索要独立锁屏凭据。主空间 u0 与任何其它 Secure/LockSettings 键均原样透传；MIUI 类不存在时安全跳过，不影响模块加载。
- 保持 1.0.35 的 `set-space-freeze` 启用/禁用语义不变，不恢复 `stopUser`，不回退已修好的微信/QQ 登录链，也不改 cebian。本版只补齐小云/cebian 已有、MiApp 缺失的免锁元数据层。
- 回退备份：`G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v28-clone-unlock-hook/`。

## 1.0.35
versionCode: 10035

- 根治"禁用后再启用永远未解锁"：真机 `dumpsys lock_settings` 确认分身是统一锁屏（IsUseOneLockSettingEnabled=true + `unified_profile_cache_v2_<id>`），`stopUser` 会清掉 CE 密钥与 unified cache，而 `startProfile` 不会重新从主用户派生 token，所以必然停在 RUNNING_LOCKED；分身没有独立密码，主用户 PIN 直接 verify 分身不匹配。`cmd activity unlock-user` / 运行时反射 verifyCredential 均被系统拒绝。故"禁用/启用"改用新实现：新增 `set-space-freeze` RPC——禁用=冻结该 user 所有非系统应用（setApplicationEnabledSetting DISABLED_USER）+ `ActivityManager.forceStopPackage(pkg,userId)` 只停本分身进程，**不 stopUser、不清 CE 密钥**，user 保持 UNLOCKED；启用=解冻（COMPONENT_ENABLED_STATE_ENABLED）。浮窗空间管理 tab 的启用/禁用按钮改调此 RPC。对旧版本已 stopUser 造成的 LOCKED 分身，提示"需重启解锁"。

## 1.0.34
versionCode: 10034

- 解锁改为设置页预设 PIN、后台自动解锁（彻底告别键盘/IME 焦点争夺导致的闪屏）：新增 `PinCipher`（设备 serial+salt 异或+Base64 混淆，非硬件加密但非明文）、`MiAppOptions` 的 `unlockPin` 存储（文件权限收紧 0600）、`MainActivity` 设置页 PIN 输入框+保存/清除、`set-unlock-pin`/`unlock-space-stored` RPC（PIN 始终留在 system_server，不经过 IPC 明文传递）。浮窗点「解锁」直接调 `unlock-space-stored`，不再弹任何输入界面。
- 修复禁用后再启用刷新很久：`ProfileStartup` 拆出 `startOnly()`（只 startProfile 不等待 CE 解锁），启用时先 start 再后台用预设 PIN 解锁，去掉原来 10 秒轮询卡死；`boot()` 轮询缩短到 2 秒且 running 即返回。
- 修复应用列表点选后自动跳到顶部：`appRow` 点击只更新本行选中态与 footer 按钮，不再 `render()` 重建整个列表（避免 ScrollView 位置归零）。

## 1.0.33
versionCode: 10033

- 彻底修复点「解锁」后浮窗反复闪烁：根因是 overlay window 里的 EditText 请求焦点，MIUI 镜像输入法把 overlay 判为无效 IME inset target，焦点在浮窗与底层 Activity 间反复横跳，导致浮窗 window 每 0.3s show/dismiss 一次（日志 ENTER_FLOAT_WINDOW/EXIT_FLOAT_WINDOW 循环、showImePostLayout cancelled）。改为浮窗内自绘 PIN 数字键盘（0-9/清空/删除），密码显示框改为不可聚焦的 TextView，彻底不碰系统软键盘；`UnlockHelper` 纯数字 PIN 优先用 `createPin` 验证、失败回退 `createPassword`。

## 1.0.32
versionCode: 10032

- 修复空间管理「解锁」弹窗闪烁、不弹输入法、UI 简陋：原实现把密码输入框 `rows.addView(box, 0)` 插进滚动列表顶部，点击/焦点变化触发列表重排且输入框被 render() 清理，造成闪烁；现改为独立的居中对话框（叠在浮窗遮罩之上，300dp 卡片、独立 scrim），不再进入列表。输入框通过 `input.post()` 延迟 `requestFocus()` + `InputMethodManager.showSoftInput()` 显式弹出键盘；关闭时从父容器移除并隐藏键盘。

## 1.0.31
versionCode: 10031

- 迷你浮窗布局调整：卡片宽度 420dp→340dp、高度固定 500dp（内容区 ScrollView weight=1 撑满并可滚动）；应用管理 tab 的空间选择胶囊移到固定区（ScrollView 之外），不再随应用列表滚动；应用卡片上下 padding 9dp→14dp、item 间距统一为 8dp；去掉标题「空间管理」左侧的图标。

## 1.0.30
versionCode: 10030

- 修复迷你浮窗 tab 切换时内容叠加：`render()` 清理旧 view 的阈值写成 `> 3`，但 card 固定 child 只有 header+tabs 两个，旧 ScrollView 留在 index 2 不被删除，导致「空间管理」和「应用管理」两个 tab 内容同时显示、卡片被撑到接近全屏。改为 `> 2`，切 tab 时彻底移除旧 content+footer。

## 1.0.29
versionCode: 10029

- 修复 `unlock-space` 在 Android 17 上的凭据响应解析：`verifyCredential` 请求 `flags=1` 以获取 GateKeeper password handle；成功判定改用 `VerifyCredentialResponse.isMatched()`，解锁 token 改用 `getGatekeeperPasswordHandle()`（不再误用 HAT）。

## 1.0.28
versionCode: 10028

- 修复 unlock-space RPC：隐藏系统类（LockSettingsInternal/LocalServices/LockscreenCredential）改用 system_server classloader（ums.getClass().getClassLoader()）加载，解决 ClassNotFoundException。

## 1.0.27
versionCode: 10027

- 迷你浮窗按 cebian 空间管理样式重做：420dp 宽 / 24dp 圆角 / 12dp 阴影 / 顶部图标+标题栏 / 列表项 16dp 圆角选中态；新增顶部胶囊 tab「空间管理」「应用管理」。
  - 空间管理 tab：多选空间（主空间/系统分身不可选），底部「启用」「禁用」胶囊按钮批量操作；"已启动但未解锁"空间行内显示「解锁」入口。
  - 应用管理 tab：顶部空间选择胶囊，列出应用可多选，底部「启动」「冻结」「卸载」胶囊按钮批量操作；卸载二次确认。
- 新增 `unlock-space` RPC：浮窗内输入锁屏密码，后台走 AOSP verifyCredential→GateKeeper HAT→AMS.unlockUser 链路解锁 CE 存储，密码不落盘。
- 修复冻结状态误判：只有 COMPONENT_ENABLED_STATE_DISABLED/DISABLED_USER 才算冻结，默认值(0)不再误显示为"已冻结"。
- 真机确认 996=RUNNING_LOCKED、997/999=RUNNING_UNLOCKED；`lock_settings verify` 仅验证密码不解锁 CE，故走 HAT+unlockUser 链路。回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v18-overlay-redesign/`。

## 1.0.26
versionCode: 10026

- 修复空间「启用」后 UI 仍显示「已禁用」：`ProfileStartup.boot` 在 `startProfile` 成功但 CE storage 未解锁（RUNNING_LOCKED）时抛「分身空间未解锁或不可显示」，导致 `set-space-state(enable)` RPC 失败、UI 不刷新。现改为只要 `isUserRunning` 为真即视为启用成功（用户需自行在系统设置完成解锁，模块无法绕过凭据）。真机验证 startProfile 后用户确为 running。
- 1.0.25 已真机验证空间「禁用」生效（force=true 后 `pm list users` 去掉 running、UI 变「已禁用」）；应用管理列应用正常；开关无闪烁。回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v17-enable-state/`。

## 1.0.25
versionCode: 10025

- 修复空间「禁用」不生效：`ActivityManagerService.stopUser(userId, force, callback)` 的 force 必须为 `true`，否则对有运行中应用的分身不会真正停止（真机验证 `cmd activity stop-user -f <id>` 可停、不带 -f 无效）。1.0.24 传 false 导致 stopUser 被调用但空间仍 running。改为 `stopUser(id, true, null)`。
- 真机验证：1.0.24 已确认开关死循环根治、应用管理正确列出应用（getInstalledPackages+getList 修复生效）。回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v16-stop-force/`。

## 1.0.24
versionCode: 10024

- 修复 Android 17 反射 API 不兼容导致的管理页功能失效（从 services.jar 解析真实方法签名后逐一校正）：
  - 空间「禁用」：`ActivityManagerService.stopUser` 在 Android 17 为 `(int, boolean, IStopUserCallback) -> int`，旧代码只传 1 个参数报 NoSuchMethodException；且旧代码把 int 返回值当 Boolean 判断（永远失败）。改为 `stopUser(id, false, null)` 并判断返回 0=成功。
  - 空间「删除」：`ActivityManagerService` 无 `removeUser`，改用 `UserManagerService.removeUser(int) -> boolean`。
  - 应用管理不显示应用：`IPackageManager` 无 `getInstalledPackagesAsUser`，改用 `getInstalledPackages(long, int)`，其返回 `PackageInfoList` 包装类，需 `getList()` 解包为 `List<PackageInfo>`。
- 上一版 1.0.23 已验证开关闪烁根治；本版只修上述反射调用。回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v15-reflect-fix/`。

## 1.0.23
versionCode: 10023

- 修复管理页「自动启动分身空间」开关无限闪烁 + 反复 toast「设置失败」：根因是 options 文件放在 `/data/local/tmp/miapp_xspace`（SELinux `shell_data_file`），system_server（`u:r:system_server:s0`）无权写入，`mkdirs`/写 `.tmp` 均被拒（ENOENT→EACCES），写失败后开关回弹触发 listener 递归死循环，把 system_server CPU 打到 90%+、占满 Binder 线程，连带导致应用管理不显示、空间启停删全部 RPC 超时无效。
- 将 `MiAppOptions.DIR` 迁移到 `/data/system/miapp_xspace`（`system_data_file`，与 `Registry.DIR` 一致，system_server 可读写；CLI/launcher 可读），保留旧 `/data/local/tmp` 文件读取兜底；`service.sh` 的 autoBoot 读取路径同步迁移。
- 修复开关回弹递归：`loadOptions()` 程序化 `setChecked` 与失败回弹均加 `suppressAutoBoot` 标志抑制 listener，杜绝死循环。
- 上一版 1.0.22 已真机验证浮窗正常；本版只修管理页写文件与开关循环。回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v14-options-path/`。

## 1.0.22
versionCode: 10022

- 新增可由 shell 广播触发的迷你空间管理悬浮卡片：宽度约 300dp，只列系统分身与模块额外分身，提供逐行「启 / 禁」与刷新；不打开主界面、不依赖 cebian 侧改动。
- 新增导出广播 `io.github.isxlan0.miappxspace.action.SPACE_MANAGE_MINI`，支持 `mode=show|dismiss|toggle`（默认 toggle）。cebian 边缘手势的“执行 Shell 命令”**必须用显式组件**（Android 8+ 隐式广播无法拉起静态 receiver，实测隐式命令即使加 `FLAG_INCLUDE_BACKGROUND` 也无效）：
  `am broadcast -n io.github.isxlan0.miappxspace/.SpaceManageMiniReceiver -a io.github.isxlan0.miappxspace.action.SPACE_MANAGE_MINI --es mode toggle`
  （显示用 `--es mode show`，收起用 `--es mode dismiss`）。
- 安装时通过 `appops set ... SYSTEM_ALERT_WINDOW allow` 自动授予悬浮窗权限；失败时仍可在系统设置手动授权。回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v13-overlay/`。

## 1.0.21
versionCode: 10021

- 管理页新增「应用管理」：按空间下拉列出每个空间包含的应用（名称、包名、启用/冻结状态、系统应用标记）；支持启动；克隆空间的非系统应用支持冻结/解冻与卸载，卸载有二次确认。主空间应用只提供启动，避免误删原件。
- 新增 `list-space-packages` / `space-package-action` 系统 Hook RPC。回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v12-app-ui/`。

## 1.0.20
versionCode: 10020

- 管理页新增「空间管理」：列出主空间、系统分身 999 与所有模块额外分身，显示名称和运行状态；支持启用（startProfile）、禁用（stopUser）和删除；删除仅对模块自有空间开放，并有二次确认提示。
- 删除空间会移除该 profile 及模块注册表记录；同一 ID 删除后需重启才能重新创建。
- 桌面圆形角标路线已放弃；本版未修改角标路径。回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v11-space-ui/`。

## 1.0.19
versionCode: 10019

- 管理页新增「分身空间设置」：可开关「自动启动/解锁分身空间」，并提供「立即启动/解锁分身空间」按钮；设置通过系统 Hook RPC 持久化到共享 options 文件，开机脚本按开关决定是否执行 boot-spaces。
- 桌面圆形角标路线经提取桌面 APK 分析后放弃：HyperOS 桌面无 Java dex、角标在 Flutter/native 层，现有 native hook 只能识别分身用户，不能可靠把 `ic_corp_icon_xspace` 角标绘制到 clone 图标；本版不再改角标逻辑。
- 选择面板 `compoundDrawablePadding=4dp` 已随 1.0.18 生效，本版未重复改动。
- 回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v10-autoboot-switch/`。

## 1.0.18
versionCode: 10018

- 桌面分身图标尝试显示 MIUI 原生 XSpace 圆形角标：`ClientHook` 不再对 999 / 模块额外分身短路返回未 badge 图标，改走系统原生 `getUserBadgedIcon`/`IconDrawableFactory.getBadgedIcon`；`DisplayHooks` 对 clone 用户的 `UserManagerService.hasBadge()` 由强制 false 改为 true。
- 保留 native badge artwork 把额外分身映射到 999 的兼容逻辑，标题数字后缀 `1001-user` 不变（999=2、998=3、997=4…991=10）。仅放开 badge 呈现，未动分身创建/SSO/resolver/QUIET_MODE 逻辑。
- 该版本需要刷入并重启验证；失败回退备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v9-native-badge/`。

## 1.0.17
versionCode: 10017

- 选择面板复选框圆圈与文字间距由 12dp 调回 4dp。仅 `SecurityUi.chooser()` 一行改动。

## 1.0.16
versionCode: 10016

- 选择面板细节微调（仍只改 `SecurityUi.chooser()` 呈现层）：标题与图标行间距缩小（容器顶部 padding 8dp→2dp）；复选框圆圈与文字间距加大（compoundDrawablePadding 12dp）；复选框行按第一个图标的居中偏移动态设置左 padding，与应用行左侧视觉对齐；隐藏横向滑动提示线（scrollbar 关闭）。

## 1.0.15
versionCode: 10015

- 选择面板 UI 再调整：由 3 列网格改为**单行横向排列**，一屏恰好显示 4 个，超过 4 个的实例可横向滑动查看；图标从 56dp 缩到 44dp，图标与名称的间距加大到 12dp。仍只改 `SecurityUi.chooser()` 的呈现层，选择/记忆/启动逻辑未动。

## 1.0.14
versionCode: 10014

- 按用户要求回退 1.0.13 的全部功能改动（`ProfileStartup` / `ProfileBackend` / `ProfileControl` / `CloneSlots` / `service.sh` 恢复为 1.0.12 原样），仅保留选择面板的 UI 调整。1.0.13 真机结果：应用能打开、不闪退，但微信/QQ 登录都不再弹选择面板，故整体回退。
- 选择器 UI 由竖排「左图标右文字」列表改为 **3 列网格**：每格上方 56dp 应用图标、下方 13sp 居中名称，整行按权重均分、居中显示，最多 4 行并限高 400dp 可滚动。默认项记忆、点击启动、取消逻辑均未改动；仅 `SecurityUi.chooser()` 的呈现层。
- 改动文件：`SecurityUi.java`、`CHANGELOG.md`。回退基线备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v8/`。

## 1.0.13
versionCode: 10013

- 已作废：真机结果为应用可打开、不闪退，但微信/QQ 登录都不再弹选择面板，故在 1.0.14 整体回退本版的全部功能改动。
- 根治真机「分身4（user 997）所有应用都打不开」：`997` 的 flags 被显式置入 `QUIET_MODE`（`8392848 = 8392720 + 0x80`，`/data/system/users/997.xml` 有 `lastRequestQuietModeEnabledCall`），`am start --user 997` 只能得到 `UnlaunchableAppActivity`；而 `ProfileStartup.boot()` 原先只检查 `isUserUnlocked && isUserVisible`，不检查 quiet，补跑 `boot-spaces` 还会误报 `ready: unlocked and visible`。
- 反编译定死：`UserManagerService.setQuietModeEnabled:(IZLandroid/content/IntentSender;Ljava/lang/String;)V` 是私有方法，直接翻转 `UserInfo.flags ^= 0x80`、写回 `users/<id>.xml` 并自调 `startProfileWithListener`，**没有权限检查、不需要 IntentSender**；公开 `requestQuietModeEnabled` 则必须经过 `ensureCanModifyQuietMode`，`flags=2` 只对 managed profile 有效，CLONE profile 从 root/system binder 调用只会返回 false 或抛 `Invalid flags: 2. Can't skip credential check for the user`，无法现场恢复。1.0.13 改由 system_server 内的真实 `UserManagerService`（`ProfileBackend.ums`）反射调用私有 setter，清完再 `startProfile`，并把 `!isQuietModeEnabled` 加入就绪判定。
- 新增 system_server RPC `heal-quiet`：只遍历模块自有分身（`spaces(p)`），对每个仍有 quiet 的空间清标志并重新 boot，返回 `healed` 数组；root CLI 增加 `heal-quiet` 命令。`service.sh` 开机那次 `boot-spaces` 可能太早（真机日志三条全是 `分身空间未解锁或不可显示`），之后 15 秒循环原先只做 health、永不重试；现在每 4 轮（约 60 秒）跑一次 `heal-quiet` 与 `boot-spaces`，两者都幂等。`boot-spaces` 任一分身失败时退出码改为 1，供 watchdog 判断。
- 顺手修 1.0.6 扩槽位时的遗留：`ProfileControl.space()` 不再硬编码只允许 `998/997`，改为 `CloneSlots.EXTRA_MIN..EXTRA_MAX`；`help` 文案与 `CloneSlots.description()` 统一为 `1001-id`（桌面编号），不再出现「分身4 被描述成分身3」的差 1 问题。
- 改动文件：`ProfileStartup.java`、`ProfileBackend.java`、`ProfileControl.java`、`CloneSlots.java`、`module/service.sh`、`CHANGELOG.md`。备份 `G:/WorkBuddyData/MiAppRepeatedlyPass-backup-v8/`。

## 1.0.12
versionCode: 10012

- 依据真机补充「QQ 已完全正常；除主空间外所有空间（含系统 999）的拼多多都能弹选择器但微信登录不成功」，修正 1.0.11 的覆盖范围与根因描述。
- 反编译定死完整链路：`resolveActivity` 的局部变量为 `userId` / `callingUserId`，`putCachedCallingRelation(aimPkg, callingPackage, cachedUserId)` 的第三参数就是 `callingUserId`；原生 `XSpaceResolveActivity` 在 u0 重发被选中的实例后，`checkXSpaceControl ... callingUserId:0` 恒成立，与 1.0.10 把 `resolveXSpaceIntent.args[6]` 钉成 0 无关。回调侧 `getCachedUserId(Intent, callingPackage)` 读取并移除 `android.intent.extra.xspace_cached_uid`，返回值直接作为 `resolveActivity` 的 `userId` 传给 `IPackageManager.resolveIntent(...userId...)`，因此缓存写 0 就必然 `START u0`。
- 1.0.12 把 pending 登记条件从「仅模块 owned 分身 998～991」放宽为「`aimPkg == com.tencent.mm` 且源用户为系统 999 或 998～991」，主空间 0 不登记；并只对微信关系生效，QQ（已完全正常）与其它 SSO 零改动。日志标记改为 `WeChat SSO cached relation pinned to source user: <user> (1.0.12)`。

## 1.0.11
versionCode: 10011

- 修正 1.0.10 的微信回调落点：`XSpaceManagerServiceImpl.resolveXSpaceIntent` 的 `userId` 被钉成 0 后，MIUI 在 `putCachedCallingRelation(aimPkg, callingPackage, userId)` 里把 `微信@拼多多` 的回调用户也记成了 0；微信 SDK 回调是重新 `startActivity` 一个 `com.xunmeng.pinduoduo/.wxapi.WXEntryActivity`（无 `resultTo`），于是落到 u0 的拼多多、分身仍停在登录页。QQ 通过 `resultTo` 回传，所以不受影响。1.0.11 只对模块额外分身自己触发的原生 resolver 记录源用户，并在该次 `putCachedCallingRelation` 里把 0 改回源分身（998～991），使回跳落到 `START u998 .../.wxapi.WXEntryActivity`；resolver 本体仍保持 u0，主空间、系统 999 与普通 XSpace 路径零改动。
- 备注：本版未刷入真机；后续反编译与用户反馈证明其根因描述有误（并非 1.0.10 钉 0 所致）且未覆盖系统 999，已由 1.0.12 取代。

## 1.0.10
versionCode: 10010

- 修正 1.0.9 只改 `ActivityStarter.Request.userId` 的不足：`ActivityInfo` 已在 `XSpaceManagerServiceImpl.resolveXSpaceIntent` 内按 clone userId 解析完，导致 QQ 仍以 u996 构造 ActivityRecord 并崩溃、微信拿到 null aInfo 报 `-92`。1.0.10 在 `resolveXSpaceIntent` 解析前把 `userId` 参数也钉回 0，使 resolver 的 ActivityInfo 与 ActivityRecord 都落在 u0；原调用身份与其它 XSpace 路径保持不变。

## 1.0.9
versionCode: 10009

- 修正 1.0.8 钩点时机：`checkXSpaceControl` 在 `ActivityStarter$Request.resolveActivity` 内部才把原始 Intent 换成系统 `XSpaceResolveActivity`，因此进入前判断永远看不到 resolver。1.0.9 改为在 `Request.resolveActivity` 与 `ActivityStarterImpl.resolveXSpaceIntent` 返回后识别模块额外分身发起的 resolver，并把 `request.userId` 钉回 0；不再改写 `realCallingUid`，避免破坏 SSO 调用身份。

## 1.0.8
versionCode: 10008

- 修复模块额外分身调用系统 XSpace 选择器时被以 clone userId 启动的问题：在 `ActivityStarter$Request.resolveActivity` 与 `startActivityInner` 层把该面板 userId 钉回 0，避免安全核心组件在分身进程里 ClassNotFound / `-92`。

## 1.0.7
versionCode: 10007

- 恢复主空间与系统 999 的原有 cached calling relation 路由顺序，修正 1.0.6 造成的主空间/999 弹窗与登录回归。
- 模块额外分身（998～991）单独走原生 resolver，并允许目标应用只有一个实例时也显示选择面板。

## 1.0.6
versionCode: 10006

- 模块额外分身从 998/997 两个扩展到 998～991 八个，连同系统 999 最多九个分身。
- 修复模块分身内第三方应用 SSO 不弹系统选择面板：目标应用未安装在该分身或存在 cached calling relation 时，也按原生 resolver 让用户选择目标实例。
- 桌面原生标题适配多位显示编号（分身 10 对应用户 991）。

## 1.0.5
versionCode: 10005

- 修复桌面动态扫描BUG。
- 修复打开时显示未激活BUG。
- 新增状态提示
- 移除 LSP 模块页面中过时的“已知问题”说明。

## 1.0.4
versionCode: 10004

- 新增Magisk模块与XP模块的动态扫描支持
- 新增挂载前的系统库检查
- 修复 Xiaomi 15 Ultra OS4.0.4.0.XOACNXM 安装失败的问题。
- 安装日志增加设备、系统、Root、LSPosed 和模块版本完整诊断。
- 迁移至 libxposed API 102，不再支持 legacy，升级后需重启。
- 应用内显示激活状态、框架版本和 API；模块简介动态显示运行状态或失败原因。

- 该版本存在非常多BUG，请不要使用

## 1.0.3
versionCode: 10003

- 移除安装器对 Hybrid Mount 的强制检查，可自由使用其他元模块。

## 1.0.2
versionCode: 10002

- 修复分身通知管理，并接入系统设置作用域。
- 修复分身搜索、权限管理及相关页面的跳转。

## 1.0.1
versionCode: 10001

- 安装时扫描当前 ROM，自动生成 Java 方法、资源和原生库的适配配置。
- 完善自动适配、安装步骤和设备反馈说明。

## 1.0.0
versionCode: 10000

- 发布 MiApp XSpace，统一模块 ID 与 Hook APK 包名。
- 在系统自带分身之外提供两个分身位置。
- 增加独立的模块关于页面。
