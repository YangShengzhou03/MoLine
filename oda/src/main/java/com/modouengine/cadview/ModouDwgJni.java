package com.modouengine.cadview;

/**
 * Modou CAD 绘图内核的 Java 侧入口。
 *
 * <p>授权：本项目已获得 ODA Drawings SDK 商业授权，本文件在授权范围内使用。
 *
 * <p>与 {@code libmodou_jni.so} 的导出符号一一对应，全部为 static native，不使用 thiz。
 * 方法顺序与分组即对外约定，新增接口请追加在对应分组末尾，避免打乱已有 JNI 符号表。
 *
 * <p>参数约定：
 * <ul>
 *   <li>坐标类 float 为屏幕像素，入口内部统一换算成 CAD 世界坐标；</li>
 *   <li>返回 String 的标注接口给的是新对象 handle，按 handle 增删，不遍历整图；</li>
 *   <li>凡是可能失败的入口返回 boolean，不抛异常。</li>
 * </ul>
 *
 * <p>调用顺序约定：{@link #init} → {@link #open}/{@link #openSafe} → {@link #createRenderer}
 * → 视图与标注操作 → {@link #saveDwg} → {@link #destroyRenderer} → {@link #close}。
 */
public final class ModouDwgJni {

    static {
        System.loadLibrary("modou_jni");
    }

    private ModouDwgJni() {}

    // ---------------- 生命周期 ----------------
    public static native boolean init(String dataDir);
    public static native void    finit();
    public static native void    close();

    // ---------------- 打开 / 保存 ----------------
    /** 安全模式打开（只读）。 */
    public static native boolean open(String path);
    /** 普通模式打开。 */
    public static native boolean openSafe(String path);
    /** 保存到上次打开时的路径；目标为 .dwf/.dwfx 时走 DWF 导出。 */
    public static native boolean saveDwg();
    /** 注册目录下的 ttf/ttc/shx 字体。 */
    public static native boolean loadFont(String dirOrFile);

    // ---------------- 渲染 ----------------
    public static native boolean createRenderer(int width, int height);
    public static native void    renderFrame();
    public static native void    destroyRenderer();

    // ---------------- 视图 ----------------
    public static native void    viewTranslate(float dx, float dy);
    public static native void    viewScale(float factor);
    public static native boolean viewCanRotate();
    public static native void    viewRotate(float angle);
    public static native void    viewOrbit(float dx, float dy);
    public static native int     viewGetRenderMode();
    public static native void    viewSetRenderMode(int mode);
    public static native void    viewExtent();
    public static native void    viewRegen();
    public static native void    viewRegenAll();
    /** 布局名，内核实际返回单个字符串（"Model|Layout1" 形式），非 String[]。 */
    public static native String viewGetLayouts();
    public static native int     viewGetCurrLayout();
    public static native void    viewSetLayout(int index);
    public static native void    viewSetLayer(String name, boolean on);
    public static native boolean viewGetLayer(String name);

    // ---------------- 画笔 / 量算 / 选择 ----------------
    public static native void  penDown(float x, float y);
    public static native void  penMove(float x, float y);
    public static native void  penUp();
    public static native float calcLength();
    public static native float calcArea();
    public static native void  crossFirst(float x, float y);
    public static native void  crossNext(float x, float y);
    public static native void  crossClosed();
    public static native void  crossEnd();

    // ---------------- 块 ----------------
    public static native boolean createBlock(String name, float[] xs, float[] ys);

    // ---------------- 标注 ----------------
    /** 4 个角点（8 个 float）+ 颜色 + 标志位，返回新对象 handle。 */
    public static native String markCloudText(String text, int color, int flag,
                                              float x1, float y1, float x2, float y2,
                                              float x3, float y3, float x4, float y4);
    public static native String markCloudTextByInfo(String info);
    public static native void   markCross(float x, float y);
    public static native void   markCrossClear();
    public static native void   markSetInfo(int color, float textHeight);
    public static native void   markTextFirst(float x, float y);
    public static native void   markTextSecond(String text);
    public static native void   markDel(String handle);
    public static native boolean markSaveFile(String path);
    public static native boolean markInsertFile(String path);
    public static native String[] getAllMarkText();

    // ---------------- 上下文 ----------------
    public static native void saveContext();
}
