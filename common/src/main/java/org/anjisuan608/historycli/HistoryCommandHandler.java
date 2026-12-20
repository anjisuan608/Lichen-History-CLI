package org.anjisuan608.historycli;

import java.io.UncheckedIOException;
import java.util.List;

/**
 * 平台无关的命令处理器：集中实现 bash history 的全部子命令逻辑。
 * <p>各平台只需实现四个消息/执行方法（发送可翻译消息、发送错误、发送列表行、执行展开命令），
 * 外加 {@link #reloadConfig()}（重载配置并应用到存储）。修改任一子命令只需修改本类一次，
 * 所有端（fabric/neoforge/forge/bukkit/velocity/bungee）同步生效。</p>
 * <p>消息以翻译键（key）下发给平台层，平台层用各自翻译 API（如 {@code Component.translatable}）渲染。
 * 消息的可变参数是 <b>key 之外的实参</b>，平台层不得把 key 自身作为第一个参数重复传入。</p>
 *
 * @param allowFull true=完整命令（支持 reload / -d / ! 系列）；false=普通命令（bash 标准子集）
 */
public abstract class HistoryCommandHandler {

    /** 本 mod 的翻译键常量。 */
    public static final class Keys {
        public static final String STORE_NOT_INIT = "historycli.msg.store_not_init";
        public static final String HISTORY_CLEARED = "historycli.msg.history_cleared";
        public static final String HISTORY_WRITTEN = "historycli.msg.history_written";
        public static final String HISTORY_APPENDED = "historycli.msg.history_appended";
        public static final String HISTORY_LOADED = "historycli.msg.history_loaded";
        public static final String HISTORY_DELETED = "historycli.msg.history_deleted";
        public static final String INVALID_INDEX = "historycli.msg.invalid_index";
        public static final String CONFIG_RELOADED = "historycli.msg.config_reloaded";
        public static final String CONFIG_RELOAD_FAILED = "historycli.msg.config_reload_failed";
        public static final String IO_ERROR = "historycli.msg.io_error";
        public static final String INTERNAL_ERROR = "historycli.msg.internal_error";
        public static final String NOT_EXECUTABLE = "historycli.msg.not_executable";
        public static final String NO_MATCH = "historycli.msg.no_match";
        public static final String UNKNOWN_COMMAND = "historycli.msg.unknown_command";
        public static final String NO_HISTORY = "historycli.msg.no_history";
        public static final String UNSUPPORTED_PLAIN = "historycli.msg.unsupported_plain";
        public static final String NO_PERMISSION = "historycli.msg.no_permission";
        public static final String HELP_TITLE = "historycli.help.title";
        public static final String HELP_USAGE = "historycli.help.usage";
        public static final String HELP_OPTIONS = "historycli.help.options";
        public static final String HELP_OPTIONS_PLAIN = "historycli.help.options_plain";
        public static final String HELP_BANG = "historycli.help.bang";
    }

    /**
     * 展开递归深度上限：同一线程内（Bukkit/Fabric/NeoForge/Forge 的同步派发）最多允许几层
     * {@code !} 展开。内容层的 {@link #isOwnBangInvocation} 已能挡住已知形态，
     * 这里再加一道兜底，避免历史里出现未预料到的形态时把命令线程打栈溢出。
     */
    private static final int MAX_EXPANSION_DEPTH = 4;
    private static final ThreadLocal<Integer> EXPANSION_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final HistoryStore store;
    private final boolean allowFull;

    protected HistoryCommandHandler(HistoryStore store, boolean allowFull) {
        this.store = store;
        this.allowFull = allowFull;
    }

    /** 是否为完整命令（支持 reload / -d / ! 系列）。 */
    public boolean allowFull() {
        return allowFull;
    }

    /** 获取当前历史存储。子类可覆盖以实现延迟初始化（如集成服务器）。 */
    protected HistoryStore store() {
        return store;
    }

    /** 平台实现：发送可翻译的普通消息（key + 参数）。 */
    protected abstract void sendMessage(String key, Object... args);

    /** 平台实现：发送可翻译的错误消息（key + 参数）。 */
    protected abstract void sendError(String key, Object... args);

    /** 平台实现：发送列表行（字面，不翻译）。 */
    protected abstract void sendRow(String text);

    /**
     * 带序号的列表行：默认把「序号 + 两空格 + 命令」拼好后交给 {@link #sendRow(String)}，
     * 现有平台行为完全不变。需要按序号做交互（如 Paper 端的"点击执行该条"）时覆盖本方法。
     *
     * @param index   1 起的历史序号
     * @param command 该条命令原文（不含序号前缀）
     */
    protected void sendRow(int index, String command) {
        sendRow(index + "  " + command);
    }

    /** 平台实现：真正执行一条命令（由 ! 展开后调用）。 */
    protected abstract void executeCommand(String command);

    /**
     * 平台实现：重新读取配置文件并应用到历史存储（{@code record_history} / {@code history_size} 等）。
     *
     * @return true=已重载；false=本平台不支持，处理器会回提示「配置重载失败」
     */
    protected boolean reloadConfig() {
        return false;
    }

    /**
     * 统一入口：args 为子命令参数（不含命令名）。完整/普通通过 allowFull 区分。
     *
     * @return 本次操作是否成功。Brigadier 平台据此返回 1/0，
     *         这样命令方块/自动化（{@code /execute}）能感知失败，而不是永远得到"成功"。
     */
    public boolean handle(String[] args) {
        try {
            // store() 可能被子类覆盖成延迟初始化（集成服务器），它抛的异常同样要兜住
            if (store() == null) {
                sendError(Keys.STORE_NOT_INIT);
                return false;
            }
            // parse 也放进 try：args 含 null 元素时它会 NPE，那是 RuntimeException，
            // 下面的 catch 兜住它，避免逃逸到平台命令层变成无堆栈的 command.failed。
            HistoryParser.Result result = HistoryParser.parse(args);
            if (result == null) {
                return false;
            }
            return dispatch(result);
        } catch (UncheckedIOException e) {
            // 文件读写失败不应让命令/事件处理器直接抛异常，转成可翻译的错误提示。
            sendError(Keys.IO_ERROR, reason(e));
            return false;
        } catch (RuntimeException e) {
            // 任何未受检异常都会被原版吞成 command.failed 且不留堆栈（AGENTS §6），
            // 必须在这里兜住并回执，否则用户和日志都拿不到现场。
            sendError(Keys.INTERNAL_ERROR, safeDetail(e));
            return false;
        }
    }

    /**
     * 异常的可展示细节：类名 + 单行截断的 message。
     * <p>不能直接塞 {@code toString()}：mod 端走 {@code Component.translatable}，
     * 消息里的裸 {@code %} 会被内部 {@code String.format} 当格式说明而抛
     * {@link java.util.IllegalFormatException}；换行也会刷屏。</p>
     */
    private static String safeDetail(Throwable t) {
        String msg = t.getMessage();
        if (msg == null || msg.isEmpty()) {
            return t.getClass().getSimpleName();
        }
        String oneLine = msg.replace('\r', ' ').replace('\n', ' ').replace('%', '_');
        if (oneLine.length() > 120) {
            oneLine = oneLine.substring(0, 120) + "...";
        }
        return t.getClass().getSimpleName() + ": " + oneLine;
    }

    private boolean dispatch(HistoryParser.Result result) {
        switch (result.action) {
            case EMPTY:
            case LIST:
                list(result.number);
                return true;
            case LIST_EXPLICIT:
                if (!allowFull) {
                    sendError(Keys.UNSUPPORTED_PLAIN);
                    return false;
                }
                list(result.number);
                return true;
            case HELP:
                help();
                return true;
            case PARSE_ERROR:
                // 参数看不懂：给用户看帮助，但对自动化回报失败
                help();
                return false;
            case EXECUTE:
                if (!allowFull) {
                    sendError(Keys.UNSUPPORTED_PLAIN);
                    return false;
                }
                return execute(result.command);
            case CLEAR:
                store().reset();
                sendMessage(Keys.HISTORY_CLEARED);
                return true;
            case WRITE:
                store().write();
                sendMessage(Keys.HISTORY_WRITTEN);
                return true;
            case APPEND:
                store().append();
                sendMessage(Keys.HISTORY_APPENDED);
                return true;
            case READ:
                store().read();
                sendMessage(Keys.HISTORY_LOADED);
                return true;
            case DELETE:
                if (!allowFull) {
                    sendError(Keys.UNSUPPORTED_PLAIN);
                    return false;
                }
                if (store().delete(result.number)) {
                    sendMessage(Keys.HISTORY_DELETED, result.number);
                    return true;
                }
                sendError(Keys.INVALID_INDEX, result.number);
                return false;
            case RELOAD:
                if (!allowFull) {
                    sendError(Keys.UNSUPPORTED_PLAIN);
                    return false;
                }
                // 重载配置（而不是把历史文件再读一遍——那会造成条目重复）。
                if (reloadConfig()) {
                    sendMessage(Keys.CONFIG_RELOADED);
                    return true;
                }
                sendError(Keys.CONFIG_RELOAD_FAILED);
                return false;
            default:
                sendError(Keys.UNKNOWN_COMMAND);
                return false;
        }
    }

    private boolean execute(String bang) {
        if (bang == null) {
            return false;
        }
        HistoryStore store = store();
        // 平台在进入处理器前已把本次调用记入历史；不剔除的话 !! / !-1 / !n 会解析到自己，
        // 执行后再次进入处理器，形成无限递归（StackOverflowError）。
        store.dropSelfInvocation(bang);
        int depth = EXPANSION_DEPTH.get();
        if (depth >= MAX_EXPANSION_DEPTH) {
            sendError(Keys.NO_MATCH, bang);
            return false;
        }
        String expanded = store.resolve(bang);
        if (expanded == null) {
            sendError(Keys.NO_MATCH, bang);
            return false;
        }
        String command = stripLeadingSlash(expanded);
        // 两类展开结果会再次进入本处理器，必须拒绝：
        // 1) 形如 `!!` / `!5` 的字面量（历史文件被外部编辑过）；
        // 2) 形如 `historycliserver !1` 的记录行——它不以 ! 开头，但第二段是 bang 表达式，
        //    派发回本命令后会再次展开（这类行可能由"被拒绝但已被记录"的调用产生）。
        if (command.startsWith("!") || isOwnBangInvocation(command)) {
            sendError(Keys.NO_MATCH, bang);
            return false;
        }
        EXPANSION_DEPTH.set(depth + 1);
        try {
            // 入史用**剥掉前导 /** 的形态：executeCommand 随后派发时，客户端 mixin
            // 会再按剥斜杠形态记一次，两条并存会让 `!n` 序号凭空漂移。
            store.add(command);
            executeCommand(command);
            return true;
        } finally {
            EXPANSION_DEPTH.set(depth);
        }
    }

    /**
     * 判断展开结果是否是「本类命令 + bang 表达式」的形态（如 {@code historycliserver !1}）。
     * <p>这类行不以 {@code !} 开头，放行会派发回本命令并再次展开，形成无限递归。
     * 之所以还要限定首词以 {@code history} 开头：所有平台的命令名与别名
     * （historyclient/historycli/historycliserver/…/historyproxy/…）都以此为前缀，
     * 这样 {@code msg !bob} 这类首参带 {@code !} 的正常命令不会被误伤。</p>
     */
    private static boolean isOwnBangInvocation(String command) {
        // 用任意空白切分（不只是空格）：`historycliserver\t!1` 这类 Tab 分隔也要能识别，
        // 否则只剩深度上限兜底——而那是 ThreadLocal，在 executeAsync 的异步端恒为 0。
        int firstSpace = -1;
        for (int i = 0; i < command.length(); i++) {
            if (Character.isWhitespace(command.charAt(i))) {
                firstSpace = i;
                break;
            }
        }
        if (firstSpace <= 0) {
            return false;
        }
        String rest = command.substring(firstSpace + 1).trim();
        if (rest.isEmpty() || rest.charAt(0) != '!') {
            return false;
        }
        return command.regionMatches(true, 0, "history", 0, "history".length());
    }

    /**
     * 是否是一条「单 token 的 bang 展开请求」（{@code !!}、{@code !5}、{@code !-2}、{@code !tp}）。
     *
     * <p>客户端聊天入口必须先过这一关再决定拦不拦：聊天框里以 {@code !} 开头的话很多
     * （{@code !gg}、{@code !hello world}），它们是<b>聊天</b>而不是历史展开请求，
     * 一律吞掉会让玩家发不出这类消息；孤立一个 {@code !} 也放行。
     * 而 {@code !string} 的语义本来就是"一个词"，多词输入本就不该被当成展开请求。</p>
     */
    public static boolean isBangRequest(String text) {
        if (text == null || text.length() < 2 || !text.startsWith("!")) {
            return false;
        }
        for (int i = 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                return false;
            }
        }
        return true;
    }

    private void help() {
        sendMessage(Keys.HELP_TITLE);
        sendMessage(Keys.HELP_USAGE);
        if (allowFull) {
            sendMessage(Keys.HELP_OPTIONS);
            sendMessage(Keys.HELP_BANG);
        } else {
            sendMessage(Keys.HELP_OPTIONS_PLAIN);
        }
    }

    /**
     * 去掉命令的前导 {@code /}。
     * <p>历史里两种形态都可能：聊天/事件路径录入的是不带斜杠的命令，
     * 而控制台原样录入的行可能带斜杠（如 {@code /say hi}）；执行前统一去掉。</p>
     */
    public static String stripLeadingSlash(String command) {
        return command != null && command.startsWith("/") ? command.substring(1) : command;
    }

    /**
     * 跨版本提取 {@code CommandEvent} 中的原始命令字符串。
     * <p>通过反射调用 {@code getParseResults()}，避免返回类型在 MC 26.1~26.3
     * （Brigadier {@code ParseResults}）与 MC 26.4+（{@code ParseBox$Result}）之间变化导致
     * {@link NoSuchMethodError}。</p>
     */
    public static String extractCommandFromEvent(Object event) {
        if (event == null) {
            return null;
        }
        Object parseResults;
        try {
            parseResults = event.getClass().getMethod("getParseResults").invoke(event);
        } catch (ReflectiveOperationException e) {
            return null;
        }
        if (parseResults == null) {
            return null;
        }
        try {
            // MC 26.4+: ParseBox$Result#commandString()
            Object val = parseResults.getClass().getMethod("commandString").invoke(parseResults);
            return val instanceof String s ? s : null;
        } catch (NoSuchMethodException ignored) {
            // Fall through to MC 26.1~26.3 Brigadier ParseResults
        } catch (ReflectiveOperationException e) {
            return null;
        }
        try {
            // MC 26.1~26.3: ParseResults#getReader().getString()
            Object reader = parseResults.getClass().getMethod("getReader").invoke(parseResults);
            if (reader == null) {
                return null;
            }
            Object val = reader.getClass().getMethod("getString").invoke(reader);
            return val instanceof String s ? s : null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private void list(int count) {
        List<String> snapshot = store().snapshot();
        int total = snapshot.size();
        if (total == 0) {
            sendMessage(Keys.NO_HISTORY);
            return;
        }
        int start = (count > 0 && count < total) ? total - count : 0;
        for (int i = start; i < total; i++) {
            sendRow(i + 1, snapshot.get(i));
        }
    }

    private static String reason(Exception e) {
        Throwable cause = e.getCause();
        String message = cause != null ? cause.getMessage() : e.getMessage();
        return message != null ? message : e.getClass().getSimpleName();
    }
}
