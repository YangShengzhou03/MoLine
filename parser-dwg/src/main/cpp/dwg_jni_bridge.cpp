#include <jni.h>
#include <android/log.h>
#include <cstdio>
#include <cstring>
#include <string>
#include <unordered_set>
#include <mutex>

#include "dwg.h"
extern "C" {
#include "out_dxf.h"
}

#define LOG_TAG "Moline/DWG"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

Dwg_Data g_dwg;
bool g_open = false;
// 全局解码状态互斥：nativeConvert/nativeClose 可能被不同线程调用
std::mutex g_mutex;

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_yangshengzhou_moline_dwg_jni_DwgBridge_nativeConvert(
    JNIEnv* env, jobject /*thiz*/, jstring jDwgPath, jstring jOutPath) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!jDwgPath || !jOutPath) return -1;
  if (g_open) {
    dwg_free(&g_dwg);
    memset(&g_dwg, 0, sizeof(g_dwg));
    g_open = false;
  }

  const char* dwgPath = env->GetStringUTFChars(jDwgPath, nullptr);
  const char* outPath = env->GetStringUTFChars(jOutPath, nullptr);
  if (!dwgPath || !outPath) {
    if (dwgPath) env->ReleaseStringUTFChars(jDwgPath, dwgPath);
    if (outPath) env->ReleaseStringUTFChars(jOutPath, outPath);
    return -1;
  }

  memset(&g_dwg, 0, sizeof(g_dwg));
  g_dwg.opts = 0;
  int err = dwg_read_file(dwgPath, &g_dwg);
  env->ReleaseStringUTFChars(jDwgPath, dwgPath);
  // 仅 IO/内存/内部错误才无条件放弃。INVALIDDWG 多为版本/校验不匹配
  // （如 AC1009 的 R11 兼容头），几何通常已完整解码，是否放弃取决于下面
  // 是否真的一个对象都没解出；CLASSESNOTFOUND、SECTIONNOTFOUND 等多为缺少
  // 可选段或未识别自定义对象（天正/浩辰等），同样仍应尝试导出。
  const int fatal = DWG_ERR_IOERROR | DWG_ERR_OUTOFMEM
                  | DWG_ERR_INTERNALERROR;
  if (err & fatal) {
    LOGE("dwg_read_file failed: 0x%x", err);
    dwg_free(&g_dwg);
    memset(&g_dwg, 0, sizeof(g_dwg));
    env->ReleaseStringUTFChars(jOutPath, outPath);
    return err;
  }
  if (err) {
    // 有错误位且一个对象/实体都没解出，说明文件结构确实无法识别（如损坏、
    // 加密或版本过新），直接失败，避免打开空白图纸。
    if (g_dwg.num_objects == 0 && g_dwg.num_entities == 0) {
      LOGE("dwg_read_file failed: 0x%x", err);
      dwg_free(&g_dwg);
      memset(&g_dwg, 0, sizeof(g_dwg));
      env->ReleaseStringUTFChars(jOutPath, outPath);
      return err;
    }
    LOGI("dwg_read_file with warnings: 0x%x", err);
  }
  g_open = true;
  LOGI("dwg_read_file ok: objects=%u entities=%u version=%d", (unsigned)g_dwg.num_objects,
       (unsigned)g_dwg.num_entities, (int)g_dwg.header.version);

  // 完整写出（含 TABLES/BLOCKS/OBJECTS）。个别 BLOCK_HEADER 的写入失败已被
  // vendor 补丁容忍，不会中止整段。

  // LeafCAD (ADR-042)：匿名块重名去重。部分 R2004 图纸存在多个同名 *D/*U
  // 匿名块（不同内容），DXF 按名展开时后者覆盖前者导致标注几何错乱；
  // 重复者改名为 "<原名>_<句柄十六进制>"，块定义与 INSERT/DIMENSION 引用
  // 均在写 DXF 时读取同一 name 字段，天然保持一致。
  {
    unsigned renamed = 0;
    std::unordered_set<std::string> seen;
    for (unsigned i = 0; i < g_dwg.num_objects; i++) {
      Dwg_Object *obj = &g_dwg.object[i];
      if (obj->supertype != DWG_SUPERTYPE_OBJECT
          || obj->type != DWG_TYPE_BLOCK_HEADER)
        continue;
      Dwg_Object_BLOCK_HEADER *hdr = obj->tio.object->tio.BLOCK_HEADER;
      if (!hdr || !hdr->name || hdr->name[0] != '*')
        continue;
      // 首次出现直接登记；重复者改名，避免按名展开互相覆盖。
      if (seen.insert(std::string(hdr->name)).second)
        continue;
      size_t len = strlen (hdr->name) + 16;
      char *nn = (char *)malloc (len);
      if (nn) {
        // 注意：不 free 旧 name——R18 解码器可能让多个头对象共享同一
        // TV 字符串缓冲，free 会造成悬垂指针。此处有意泄漏少量字符串。
        snprintf (nn, len, "%s_%lX", hdr->name,
                  (unsigned long)obj->handle.value);
        hdr->name = nn;
        renamed++;
      }
    }
    if (renamed)
      LOGI ("dedup anonymous block names: %u renamed", renamed);
  }

  Bit_Chain dat;
  memset(&dat, 0, sizeof(dat));
  dat.fh = fopen(outPath, "wb");
  if (!dat.fh) {
    LOGE("cannot open output %s", outPath);
    env->ReleaseStringUTFChars(jOutPath, outPath);
    return -2;
  }
  dat.version = g_dwg.header.version;
  dat.from_version = g_dwg.header.from_version;
  dat.codepage = g_dwg.header.codepage;
  dat.opts = g_dwg.opts;

  err = dwg_write_dxf(&dat, &g_dwg);
  fclose(dat.fh);
  env->ReleaseStringUTFChars(jOutPath, outPath);
  LOGI("dwg_write_dxf done: 0x%x", err);
  return err;
}

extern "C" JNIEXPORT void JNICALL
Java_com_yangshengzhou_moline_dwg_jni_DwgBridge_nativeClose(JNIEnv* /*env*/,
                                                       jobject /*thiz*/) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (g_open) {
    dwg_free(&g_dwg);
    memset(&g_dwg, 0, sizeof(g_dwg));
    g_open = false;
  }
}
