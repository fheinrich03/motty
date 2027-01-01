// JNI bridge between motty's Kotlin code and libghostty-vt.
//
// One MottyTerminal wraps a libghostty-vt terminal, its render state and a key
// encoder. The terminal is not thread-safe: the Kotlin side (GhosttyTerminal)
// holds one lock around every call into this file.
//
// The natives are registered in JNI_OnLoad, so their Kotlin names don't need
// to match JNI's name mangling. Keep NATIVE_METHODS in sync with
// app/src/main/java/dev/motty/terminal/GhosttyNative.kt.
#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include <android/log.h>
#include <ghostty/vt.h>

#define LOG_TAG "motty-vt"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

// Snapshot layout, in 32-bit ints. Keep in sync with TerminalSnapshot.kt.
#define SNAP_HEADER_INTS 16
#define SNAP_CELL_INTS 4
#define SNAP_COLS 0
#define SNAP_ROWS 1
#define SNAP_DEFAULT_BG 2
#define SNAP_DEFAULT_FG 3
#define SNAP_CURSOR_COLOR 4
#define SNAP_CURSOR_X 5
#define SNAP_CURSOR_Y 6
#define SNAP_CURSOR_FLAGS 7
#define SNAP_EXTRAS_START 8
#define SNAP_EXTRAS_LEN 9
#define SNAP_VIEWPORT_AT_BOTTOM 10

// Cell flag bits. Bits 0-10 are GhosttyStyleFlags (attributes and underline).
#define CELL_HAS_FG (1 << 11)
#define CELL_HAS_BG (1 << 12)
#define CELL_WIDE_SHIFT 13
#define CELL_HAS_EXTRA (1 << 15)
#define CELL_SELECTED (1 << 16)

#define CURSOR_VISIBLE (1 << 0)
#define CURSOR_BLINKING (1 << 1)
#define CURSOR_WIDE_TAIL (1 << 2)
#define CURSOR_STYLE_SHIFT 8

// Keys the Kotlin side can send. Keep in sync with TerminalKey.kt.
enum {
  MOTTY_KEY_ENTER = 1,
  MOTTY_KEY_TAB = 2,
  MOTTY_KEY_ESCAPE = 3,
  MOTTY_KEY_BACKSPACE = 4,
  MOTTY_KEY_DELETE = 5,
  MOTTY_KEY_UP = 6,
  MOTTY_KEY_DOWN = 7,
  MOTTY_KEY_LEFT = 8,
  MOTTY_KEY_RIGHT = 9,
  MOTTY_KEY_HOME = 10,
  MOTTY_KEY_END = 11,
  MOTTY_KEY_PAGE_UP = 12,
  MOTTY_KEY_PAGE_DOWN = 13,
  MOTTY_KEY_INSERT = 14,
  MOTTY_KEY_SPACE = 15,
  MOTTY_KEY_F1 = 20,  // F1..F12 are 20..31
  MOTTY_KEY_A = 40,   // A..Z are 40..65
  MOTTY_KEY_DIGIT_0 = 70,  // 0..9 are 70..79
};

#define SCROLLBACK_MAX_BYTES ((size_t)16 * 1024 * 1024)

// Largest clipboard text a program may set with OSC 52. Android hands the clipboard over Binder,
// whose transactions share 1 MB per process, and the text travels as UTF-16 there.
#define CLIPBOARD_MAX_BYTES ((size_t)256 * 1024)

typedef struct {
  GhosttyTerminal terminal;
  GhosttyRenderState render_state;
  GhosttyRenderStateRowIterator row_iterator;
  GhosttyRenderStateRowCells row_cells;
  GhosttyKeyEncoder key_encoder;
  GhosttyKeyEvent key_event;
  GhosttyMouseEncoder mouse_encoder;
  GhosttyMouseEvent mouse_event;

  // Bytes the terminal wants to send back to the host (write_pty callback).
  uint8_t* pending;
  size_t pending_len;
  size_t pending_cap;

  // Text the program put on the clipboard (OSC 52), until Kotlin takes it.
  uint8_t* clipboard;
  size_t clipboard_len;
  bool clipboard_set;
  // Size of the last clipboard text dropped for being over CLIPBOARD_MAX_BYTES, or 0.
  size_t clipboard_dropped;
} MottyTerminal;

static void on_write_pty(GhosttyTerminal terminal, void* userdata, const uint8_t* data, size_t len) {
  (void)terminal;
  MottyTerminal* m = userdata;
  if (len == 0) return;
  if (m->pending_len + len > m->pending_cap) {
    size_t cap = m->pending_cap ? m->pending_cap : 256;
    while (cap < m->pending_len + len) cap *= 2;
    uint8_t* grown = realloc(m->pending, cap);
    if (!grown) {
      LOGE("out of memory buffering %zu pty bytes", len);
      return;
    }
    m->pending = grown;
    m->pending_cap = cap;
  }
  memcpy(m->pending + m->pending_len, data, len);
  m->pending_len += len;
}

static bool is_text_mime(GhosttyString mime) {
  static const char text_plain[] = "text/plain";
  size_t n = sizeof(text_plain) - 1;
  return mime.len >= n && memcmp(mime.ptr, text_plain, n) == 0;
}

// OSC 52 and the other clipboard protocols. Runs inside vt_write, while Kotlin's byte array is
// pinned, so it only copies the text; Kotlin takes it with nativeTakeClipboard afterwards.
static void on_clipboard_write(GhosttyTerminal terminal, void* userdata, const GhosttyClipboardWrite* write) {
  (void)terminal;
  MottyTerminal* m = userdata;
  GhosttyClipboardWriteReply reply = GHOSTTY_INIT_SIZED(GhosttyClipboardWriteReply);
  reply.result = GHOSTTY_CLIPBOARD_WRITE_RESULT_UNSUPPORTED;
  for (size_t i = 0; i < write->contents_len; i++) {
    if (!is_text_mime(write->contents[i].mime)) continue;
    GhosttyString data = write->contents[i].data;
    if (data.len > CLIPBOARD_MAX_BYTES) {
      LOGW("dropped %zu bytes of clipboard text, over the %zu byte limit", data.len, CLIPBOARD_MAX_BYTES);
      m->clipboard_dropped = data.len;
      reply.result = GHOSTTY_CLIPBOARD_WRITE_RESULT_DENIED;
      break;
    }
    uint8_t* copy = malloc(data.len + 1);
    if (!copy) {
      reply.result = GHOSTTY_CLIPBOARD_WRITE_RESULT_BUSY;
      break;
    }
    if (data.len > 0) memcpy(copy, data.ptr, data.len);
    free(m->clipboard);
    m->clipboard = copy;
    m->clipboard_len = data.len;
    m->clipboard_set = true;
    reply.result = GHOSTTY_CLIPBOARD_WRITE_RESULT_SUCCESS;
    break;
  }
  write->reply(write, &reply);
}

static void motty_terminal_free(MottyTerminal* m) {
  if (!m) return;
  ghostty_mouse_event_free(m->mouse_event);
  ghostty_mouse_encoder_free(m->mouse_encoder);
  ghostty_key_event_free(m->key_event);
  ghostty_key_encoder_free(m->key_encoder);
  ghostty_render_state_row_cells_free(m->row_cells);
  ghostty_render_state_row_iterator_free(m->row_iterator);
  ghostty_render_state_free(m->render_state);
  ghostty_terminal_free(m->terminal);
  free(m->pending);
  free(m->clipboard);
  free(m);
}

static jbyteArray take_pending(JNIEnv* env, MottyTerminal* m) {
  if (m->pending_len == 0) return NULL;
  jbyteArray out = (*env)->NewByteArray(env, (jsize)m->pending_len);
  if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)m->pending_len, (const jbyte*)m->pending);
  m->pending_len = 0;
  return out;
}

static jlong native_create(JNIEnv* env, jclass cls, jint cols, jint rows) {
  (void)env;
  (void)cls;
  MottyTerminal* m = calloc(1, sizeof(MottyTerminal));
  if (!m) return 0;
  bool ok = ghostty_terminal_new(NULL, &m->terminal, (uint16_t)cols, (uint16_t)rows) == GHOSTTY_SUCCESS &&
            ghostty_render_state_new(NULL, &m->render_state) == GHOSTTY_SUCCESS &&
            ghostty_render_state_row_iterator_new(NULL, &m->row_iterator) == GHOSTTY_SUCCESS &&
            ghostty_render_state_row_cells_new(NULL, &m->row_cells) == GHOSTTY_SUCCESS &&
            ghostty_key_encoder_new(NULL, &m->key_encoder) == GHOSTTY_SUCCESS &&
            ghostty_key_event_new(NULL, &m->key_event) == GHOSTTY_SUCCESS &&
            ghostty_mouse_encoder_new(NULL, &m->mouse_encoder) == GHOSTTY_SUCCESS &&
            ghostty_mouse_event_new(NULL, &m->mouse_event) == GHOSTTY_SUCCESS;
  if (!ok) {
    LOGE("failed to create terminal %dx%d", cols, rows);
    motty_terminal_free(m);
    return 0;
  }
  ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_USERDATA, m);
  ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_WRITE_PTY, (const void*)on_write_pty);
  // Writes only: a program reading the phone's clipboard would leak it to the host.
  ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_CLIPBOARD_WRITE, (const void*)on_clipboard_write);
  size_t scrollback = SCROLLBACK_MAX_BYTES;
  ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_SCROLLBACK_MAX_BYTES, &scrollback);
  return (jlong)(intptr_t)m;
}

static void native_destroy(JNIEnv* env, jclass cls, jlong handle) {
  (void)env;
  (void)cls;
  motty_terminal_free((MottyTerminal*)(intptr_t)handle);
}

static jbyteArray native_write(JNIEnv* env, jclass cls, jlong handle, jbyteArray data, jint offset, jint length) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  jbyte* bytes = (*env)->GetPrimitiveArrayCritical(env, data, NULL);
  if (!bytes) return NULL;
  ghostty_terminal_vt_write(m->terminal, (const uint8_t*)bytes + offset, (size_t)length);
  (*env)->ReleasePrimitiveArrayCritical(env, data, bytes, JNI_ABORT);
  return take_pending(env, m);
}

static void native_resize(JNIEnv* env, jclass cls, jlong handle, jint cols, jint rows, jint cell_width,
                          jint cell_height) {
  (void)env;
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  GhosttyResult result = ghostty_terminal_resize(m->terminal, (uint16_t)cols, (uint16_t)rows,
                                                 (uint32_t)cell_width, (uint32_t)cell_height);
  if (result != GHOSTTY_SUCCESS) LOGE("resize to %dx%d failed: %d", cols, rows, result);
}

static void native_scroll(JNIEnv* env, jclass cls, jlong handle, jint delta_rows) {
  (void)env;
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  GhosttyTerminalScrollViewport scroll = {0};
  scroll.tag = GHOSTTY_TERMINAL_SCROLL_VIEWPORT_DELTA;
  scroll.value.delta = delta_rows;
  ghostty_terminal_scroll_viewport(m->terminal, scroll);
}

static void native_scroll_to_bottom(JNIEnv* env, jclass cls, jlong handle) {
  (void)env;
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  GhosttyTerminalScrollViewport scroll = {0};
  scroll.tag = GHOSTTY_TERMINAL_SCROLL_VIEWPORT_BOTTOM;
  ghostty_terminal_scroll_viewport(m->terminal, scroll);
}

static GhosttyKey to_ghostty_key(jint key) {
  if (key >= MOTTY_KEY_F1 && key < MOTTY_KEY_F1 + 12) {
    static const GhosttyKey f[] = {GHOSTTY_KEY_F1, GHOSTTY_KEY_F2,  GHOSTTY_KEY_F3,  GHOSTTY_KEY_F4,
                                   GHOSTTY_KEY_F5, GHOSTTY_KEY_F6,  GHOSTTY_KEY_F7,  GHOSTTY_KEY_F8,
                                   GHOSTTY_KEY_F9, GHOSTTY_KEY_F10, GHOSTTY_KEY_F11, GHOSTTY_KEY_F12};
    return f[key - MOTTY_KEY_F1];
  }
  if (key >= MOTTY_KEY_A && key < MOTTY_KEY_A + 26) return (GhosttyKey)(GHOSTTY_KEY_A + (key - MOTTY_KEY_A));
  if (key >= MOTTY_KEY_DIGIT_0 && key < MOTTY_KEY_DIGIT_0 + 10) {
    return (GhosttyKey)(GHOSTTY_KEY_DIGIT_0 + (key - MOTTY_KEY_DIGIT_0));
  }
  switch (key) {
    case MOTTY_KEY_ENTER: return GHOSTTY_KEY_ENTER;
    case MOTTY_KEY_TAB: return GHOSTTY_KEY_TAB;
    case MOTTY_KEY_ESCAPE: return GHOSTTY_KEY_ESCAPE;
    case MOTTY_KEY_BACKSPACE: return GHOSTTY_KEY_BACKSPACE;
    case MOTTY_KEY_DELETE: return GHOSTTY_KEY_DELETE;
    case MOTTY_KEY_UP: return GHOSTTY_KEY_ARROW_UP;
    case MOTTY_KEY_DOWN: return GHOSTTY_KEY_ARROW_DOWN;
    case MOTTY_KEY_LEFT: return GHOSTTY_KEY_ARROW_LEFT;
    case MOTTY_KEY_RIGHT: return GHOSTTY_KEY_ARROW_RIGHT;
    case MOTTY_KEY_HOME: return GHOSTTY_KEY_HOME;
    case MOTTY_KEY_END: return GHOSTTY_KEY_END;
    case MOTTY_KEY_PAGE_UP: return GHOSTTY_KEY_PAGE_UP;
    case MOTTY_KEY_PAGE_DOWN: return GHOSTTY_KEY_PAGE_DOWN;
    case MOTTY_KEY_INSERT: return GHOSTTY_KEY_INSERT;
    case MOTTY_KEY_SPACE: return GHOSTTY_KEY_SPACE;
    default: return GHOSTTY_KEY_UNIDENTIFIED;
  }
}

// Encodes one key press with the terminal's current keyboard modes (cursor key
// mode, Kitty keyboard flags, ...). `text` is the key's text without modifiers
// applied, such as "c" for Ctrl+C, or NULL for keys without text.
static jbyteArray native_encode_key(JNIEnv* env, jclass cls, jlong handle, jint key, jint mods, jstring text) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  ghostty_key_encoder_set_from_terminal(m->key_encoder, m->terminal);

  ghostty_key_event_set_action(m->key_event, GHOSTTY_KEY_ACTION_PRESS);
  ghostty_key_event_set_key(m->key_event, to_ghostty_key(key));
  ghostty_key_event_set_mods(m->key_event, (GhosttyMods)mods);
  ghostty_key_event_set_consumed_mods(m->key_event, 0);

  const char* utf8 = text ? (*env)->GetStringUTFChars(env, text, NULL) : NULL;
  uint32_t unshifted = 0;
  if (utf8) {
    GhosttyString s = {.ptr = (const uint8_t*)utf8, .len = strlen(utf8)};
    ghostty_key_event_set_utf8(m->key_event, s);
    if (s.len == 1) unshifted = (uint8_t)utf8[0];
  } else {
    GhosttyString empty = {.ptr = NULL, .len = 0};
    ghostty_key_event_set_utf8(m->key_event, empty);
  }
  ghostty_key_event_set_unshifted_codepoint(m->key_event, unshifted);

  uint8_t buf[128];
  size_t written = 0;
  GhosttyResult result = ghostty_key_encoder_encode(m->key_encoder, m->key_event, buf, sizeof(buf), &written);

  // The event keeps a pointer to the text, so clear it before releasing.
  GhosttyString empty = {.ptr = NULL, .len = 0};
  ghostty_key_event_set_utf8(m->key_event, empty);
  if (utf8) (*env)->ReleaseStringUTFChars(env, text, utf8);

  if (result != GHOSTTY_SUCCESS || written == 0) return NULL;
  jbyteArray out = (*env)->NewByteArray(env, (jsize)written);
  if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)written, (const jbyte*)buf);
  return out;
}

// The clipboard text the program set since the last call, or NULL.
static jbyteArray native_take_clipboard(JNIEnv* env, jclass cls, jlong handle) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  if (!m->clipboard_set) return NULL;
  m->clipboard_set = false;
  jbyteArray out = (*env)->NewByteArray(env, (jsize)m->clipboard_len);
  if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)m->clipboard_len, (const jbyte*)m->clipboard);
  free(m->clipboard);
  m->clipboard = NULL;
  m->clipboard_len = 0;
  return out;
}

// The size of clipboard text dropped for being too large since the last call, or 0.
static jint native_take_clipboard_dropped(JNIEnv* env, jclass cls, jlong handle) {
  (void)env;
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  size_t dropped = m->clipboard_dropped;
  m->clipboard_dropped = 0;
  return dropped > INT32_MAX ? INT32_MAX : (jint)dropped;
}

static bool viewport_ref(MottyTerminal* m, jint x, jint y, GhosttyGridRef* out) {
  if (x < 0 || y < 0) return false;
  GhosttyPoint point = {.tag = GHOSTTY_POINT_TAG_VIEWPORT, .value = {.coordinate = {.x = (uint16_t)x, .y = (uint32_t)y}}};
  return ghostty_terminal_grid_ref(m->terminal, point, out) == GHOSTTY_SUCCESS;
}

// Selects the word under a viewport cell. False if there is no word there.
static jboolean native_select_word(JNIEnv* env, jclass cls, jlong handle, jint x, jint y) {
  (void)env;
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  GhosttyTerminalSelectWordOptions options = GHOSTTY_INIT_SIZED(GhosttyTerminalSelectWordOptions);
  if (!viewport_ref(m, x, y, &options.ref)) return JNI_FALSE;
  GhosttySelection selection = {0};
  if (ghostty_terminal_select_word(m->terminal, &options, &selection) != GHOSTTY_SUCCESS) return JNI_FALSE;
  return ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_SELECTION, &selection) == GHOSTTY_SUCCESS;
}

// The current selection with its start before its end. Its grid refs are valid until the next
// mutating terminal call.
static bool ordered_selection(MottyTerminal* m, GhosttySelection* out) {
  GhosttySelection current = {0};
  if (ghostty_terminal_get(m->terminal, GHOSTTY_TERMINAL_DATA_SELECTION, &current) != GHOSTTY_SUCCESS) return false;
  return ghostty_terminal_selection_ordered(m->terminal, &current, GHOSTTY_SELECTION_ORDER_FORWARD, out) ==
         GHOSTTY_SUCCESS;
}

// Moves the selection's start (which = 0) or end (which = 1) to a viewport cell, keeping the
// other end where it is, even off screen. Returns which end the moved one is now, as dragging a
// handle past the other end swaps them, or -1 if there is no selection or the cell is invalid.
static jint native_move_selection(JNIEnv* env, jclass cls, jlong handle, jint which, jint x, jint y) {
  (void)env;
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  GhosttySelection selection = {0};
  if (!ordered_selection(m, &selection)) return -1;
  GhosttyGridRef* moved = which == 0 ? &selection.start : &selection.end;
  if (!viewport_ref(m, x, y, moved)) return -1;
  GhosttySelectionOrder order = GHOSTTY_SELECTION_ORDER_FORWARD;
  ghostty_terminal_selection_order(m->terminal, &selection, &order);
  bool swapped = order == GHOSTTY_SELECTION_ORDER_REVERSE || order == GHOSTTY_SELECTION_ORDER_MIRRORED_REVERSE;
  if (ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_SELECTION, &selection) != GHOSTTY_SUCCESS) return -1;
  return swapped ? 1 - which : which;
}

static bool screen_row(MottyTerminal* m, const GhosttyGridRef* ref, GhosttyPointCoordinate* out) {
  return ghostty_terminal_point_from_grid_ref(m->terminal, ref, GHOSTTY_POINT_TAG_SCREEN, out) == GHOSTTY_SUCCESS;
}

// Writes the selection's first and last cell as [startX, startY, endX, endY] in viewport
// coordinates. Rows may be negative or past the last row when an end is scrolled off screen.
// False if there is no selection.
static jboolean native_selection_bounds(JNIEnv* env, jclass cls, jlong handle, jintArray out) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  GhosttySelection selection = {0};
  if (!ordered_selection(m, &selection)) return JNI_FALSE;
  GhosttyGridRef top_ref;
  GhosttyPointCoordinate top, start, end;
  if (!viewport_ref(m, 0, 0, &top_ref) || !screen_row(m, &top_ref, &top) || !screen_row(m, &selection.start, &start) ||
      !screen_row(m, &selection.end, &end)) {
    return JNI_FALSE;
  }
  jint bounds[4] = {start.x, (jint)((int64_t)start.y - top.y), end.x, (jint)((int64_t)end.y - top.y)};
  (*env)->SetIntArrayRegion(env, out, 0, 4, bounds);
  return JNI_TRUE;
}

static void native_clear_selection(JNIEnv* env, jclass cls, jlong handle) {
  (void)env;
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_SELECTION, NULL);
}

// The selected text as UTF-8, with wrapped lines joined and trailing spaces trimmed, the way
// Ghostty copies it. NULL if there is no selection.
static jbyteArray native_selection_text(JNIEnv* env, jclass cls, jlong handle) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  GhosttyFormatter formatter = NULL;
  if (ghostty_formatter_terminal_new(NULL, &formatter, m->terminal) != GHOSTTY_SUCCESS) return NULL;
  jbyteArray out = NULL;
  GhosttySelection selection = {0};
  bool yes = true;
  if (ghostty_terminal_get(m->terminal, GHOSTTY_TERMINAL_DATA_SELECTION, &selection) == GHOSTTY_SUCCESS &&
      ghostty_formatter_set(formatter, GHOSTTY_FORMATTER_OPT_SELECTION, &selection) == GHOSTTY_SUCCESS &&
      ghostty_formatter_set(formatter, GHOSTTY_FORMATTER_OPT_UNWRAP, &yes) == GHOSTTY_SUCCESS &&
      ghostty_formatter_set(formatter, GHOSTTY_FORMATTER_OPT_TRIM, &yes) == GHOSTTY_SUCCESS) {
    uint8_t* text = NULL;
    size_t len = 0;
    if (ghostty_formatter_format_alloc(formatter, NULL, &text, &len) == GHOSTTY_SUCCESS) {
      out = (*env)->NewByteArray(env, (jsize)len);
      if (out && len > 0) (*env)->SetByteArrayRegion(env, out, 0, (jsize)len, (const jbyte*)text);
      ghostty_free(NULL, text, len);
    }
  }
  ghostty_formatter_free(formatter);
  return out;
}

// Whether the program tracks the mouse (tmux with mouse on, vim with mouse=a), so swipes should
// reach it as mouse wheel events instead of scrolling motty's view of the scrollback.
static jboolean native_mouse_tracking(JNIEnv* env, jclass cls, jlong handle) {
  (void)env;
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  bool tracking = false;
  ghostty_terminal_get(m->terminal, GHOSTTY_TERMINAL_DATA_MOUSE_TRACKING, &tracking);
  return tracking;
}

// Encodes |steps| mouse wheel clicks at pixel position (x, y) of the grid, up for negative
// steps (towards older output), with the program's mouse format. NULL if the program doesn't
// track the mouse.
static jbyteArray native_mouse_wheel(JNIEnv* env, jclass cls, jlong handle, jint steps, jfloat x, jfloat y,
                                     jint cell_width, jint cell_height) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  uint16_t cols = 0;
  uint16_t rows = 0;
  ghostty_terminal_get(m->terminal, GHOSTTY_TERMINAL_DATA_COLS, &cols);
  ghostty_terminal_get(m->terminal, GHOSTTY_TERMINAL_DATA_ROWS, &rows);
  if (steps == 0 || cols == 0 || rows == 0 || cell_width <= 0 || cell_height <= 0) return NULL;

  GhosttyMouseEncoderSize size = GHOSTTY_INIT_SIZED(GhosttyMouseEncoderSize);
  size.screen_width = (uint32_t)cols * (uint32_t)cell_width;
  size.screen_height = (uint32_t)rows * (uint32_t)cell_height;
  size.cell_width = (uint32_t)cell_width;
  size.cell_height = (uint32_t)cell_height;
  ghostty_mouse_encoder_set_from_terminal(m->mouse_encoder, m->terminal);
  ghostty_mouse_encoder_set(m->mouse_encoder, GHOSTTY_MOUSE_ENCODER_OPT_SIZE, &size);

  ghostty_mouse_event_set_action(m->mouse_event, GHOSTTY_MOUSE_ACTION_PRESS);
  ghostty_mouse_event_set_button(m->mouse_event, steps < 0 ? GHOSTTY_MOUSE_BUTTON_FOUR : GHOSTTY_MOUSE_BUTTON_FIVE);
  ghostty_mouse_event_set_mods(m->mouse_event, 0);
  GhosttyMousePosition position = {.x = x, .y = y};
  ghostty_mouse_event_set_position(m->mouse_event, position);

  uint8_t one[64];
  size_t one_len = 0;
  if (ghostty_mouse_encoder_encode(m->mouse_encoder, m->mouse_event, one, sizeof(one), &one_len) != GHOSTTY_SUCCESS ||
      one_len == 0) {
    return NULL;
  }
  jint count = steps < 0 ? -steps : steps;
  if (count > 64) count = 64;
  jbyteArray out = (*env)->NewByteArray(env, (jsize)(one_len * (size_t)count));
  if (!out) return NULL;
  for (jint i = 0; i < count; i++) {
    (*env)->SetByteArrayRegion(env, out, (jsize)(one_len * (size_t)i), (jsize)one_len, (const jbyte*)one);
  }
  return out;
}

// Encodes a left click (press, then release) at pixel position (x, y) of the grid, with the
// program's mouse format. A position past the last full cell, such as the strip right of the
// grid, counts as that cell: the encoder drops presses outside the grid. NULL if the program
// doesn't track the mouse. X10 tracking reports only the press.
static jbyteArray native_mouse_click(JNIEnv* env, jclass cls, jlong handle, jfloat x, jfloat y, jint cell_width,
                                     jint cell_height) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  uint16_t cols = 0;
  uint16_t rows = 0;
  ghostty_terminal_get(m->terminal, GHOSTTY_TERMINAL_DATA_COLS, &cols);
  ghostty_terminal_get(m->terminal, GHOSTTY_TERMINAL_DATA_ROWS, &rows);
  if (cols == 0 || rows == 0 || cell_width <= 0 || cell_height <= 0) return NULL;

  GhosttyMouseEncoderSize size = GHOSTTY_INIT_SIZED(GhosttyMouseEncoderSize);
  size.screen_width = (uint32_t)cols * (uint32_t)cell_width;
  size.screen_height = (uint32_t)rows * (uint32_t)cell_height;
  size.cell_width = (uint32_t)cell_width;
  size.cell_height = (uint32_t)cell_height;
  ghostty_mouse_encoder_set_from_terminal(m->mouse_encoder, m->terminal);
  ghostty_mouse_encoder_set(m->mouse_encoder, GHOSTTY_MOUSE_ENCODER_OPT_SIZE, &size);

  float max_x = (float)(size.screen_width - 1);
  float max_y = (float)(size.screen_height - 1);
  GhosttyMousePosition position = {
      .x = x < 0 ? 0 : (x > max_x ? max_x : x),
      .y = y < 0 ? 0 : (y > max_y ? max_y : y),
  };
  ghostty_mouse_event_set_button(m->mouse_event, GHOSTTY_MOUSE_BUTTON_LEFT);
  ghostty_mouse_event_set_mods(m->mouse_event, 0);
  ghostty_mouse_event_set_position(m->mouse_event, position);

  uint8_t bytes[128];
  size_t press_len = 0;
  ghostty_mouse_event_set_action(m->mouse_event, GHOSTTY_MOUSE_ACTION_PRESS);
  if (ghostty_mouse_encoder_encode(m->mouse_encoder, m->mouse_event, bytes, sizeof(bytes) / 2, &press_len) !=
          GHOSTTY_SUCCESS ||
      press_len == 0) {
    return NULL;
  }
  size_t release_len = 0;
  ghostty_mouse_event_set_action(m->mouse_event, GHOSTTY_MOUSE_ACTION_RELEASE);
  if (ghostty_mouse_encoder_encode(m->mouse_encoder, m->mouse_event, bytes + press_len, sizeof(bytes) - press_len,
                                   &release_len) != GHOSTTY_SUCCESS) {
    release_len = 0;
  }
  size_t len = press_len + release_len;
  jbyteArray out = (*env)->NewByteArray(env, (jsize)len);
  if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize)len, (const jbyte*)bytes);
  return out;
}

typedef struct {
  const uint8_t* data;
  size_t len;
} PasteText;

static bool read_paste_text(void* userdata, GhosttyString mime, GhosttyWriter writer) {
  (void)mime;
  PasteText* text = userdata;
  return text->len == 0 || writer.write(writer.userdata, text->data, text->len);
}

// Encodes pasted UTF-8 text for the program: bracketed if it asked for that (mode 2004), with
// control characters removed. Returns NULL without sending anything if the text could run
// commands (a line break outside bracketed paste) and allow_unsafe is false.
static jbyteArray native_paste(JNIEnv* env, jclass cls, jlong handle, jbyteArray data, jboolean allow_unsafe) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  jsize len = (*env)->GetArrayLength(env, data);
  jbyte* bytes = (*env)->GetByteArrayElements(env, data, NULL);
  if (!bytes) return NULL;
  PasteText text = {.data = (const uint8_t*)bytes, .len = (size_t)len};
  GhosttyString mime = {.ptr = (const uint8_t*)"text/plain", .len = 10};
  GhosttyPaste paste = GHOSTTY_INIT_SIZED(GhosttyPaste);
  paste.location = GHOSTTY_CLIPBOARD_LOCATION_STANDARD;
  paste.source = GHOSTTY_PASTE_SOURCE_CLIPBOARD;
  paste.mimes = &mime;
  paste.mimes_len = 1;
  paste.reader = (GhosttyMimeReader){.read = read_paste_text, .userdata = &text};
  paste.allow_unsafe = allow_unsafe;
  GhosttyResult result = ghostty_terminal_paste(m->terminal, &paste, NULL);
  (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
  if (result != GHOSTTY_SUCCESS) {
    if (result != GHOSTTY_REJECTED) LOGE("paste failed: %d", result);
    return NULL;
  }
  jbyteArray out = take_pending(env, m);
  return out ? out : (*env)->NewByteArray(env, 0);
}

static inline GhosttyColorRgb unpack_rgb(int32_t rgb) {
  GhosttyColorRgb c = {(uint8_t)((rgb >> 16) & 0xFF), (uint8_t)((rgb >> 8) & 0xFF), (uint8_t)(rgb & 0xFF)};
  return c;
}

// Sets the colours programs see and the terminal draws with: default background, foreground and
// cursor (a negative cursor leaves it to follow the foreground) and the 256-colour palette.
static void native_set_colors(JNIEnv* env, jclass cls, jlong handle, jint background, jint foreground, jint cursor,
                              jintArray palette) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  GhosttyColorRgb bg = unpack_rgb(background);
  GhosttyColorRgb fg = unpack_rgb(foreground);
  ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_COLOR_BACKGROUND, &bg);
  ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_COLOR_FOREGROUND, &fg);
  if (cursor >= 0) {
    GhosttyColorRgb cursor_rgb = unpack_rgb(cursor);
    ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_COLOR_CURSOR, &cursor_rgb);
  } else {
    ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_COLOR_CURSOR, NULL);
  }
  if (palette && (*env)->GetArrayLength(env, palette) == 256) {
    jint values[256];
    GhosttyColorRgb colors[256];
    (*env)->GetIntArrayRegion(env, palette, 0, 256, values);
    for (int i = 0; i < 256; i++) colors[i] = unpack_rgb(values[i]);
    ghostty_terminal_set(m->terminal, GHOSTTY_TERMINAL_OPT_COLOR_PALETTE, colors);
  }
}

static inline int32_t pack_rgb(GhosttyColorRgb c) {
  return (int32_t)(((uint32_t)c.r << 16) | ((uint32_t)c.g << 8) | (uint32_t)c.b);
}

// Fills `buffer` (a direct ByteBuffer in native byte order) with the visible
// grid: a header, SNAP_CELL_INTS ints per cell (first codepoint, fg, bg,
// flags) and then extra grapheme codepoints as [cell index, count, cps...].
// Returns the number of ints written, or -(ints needed for header and cells)
// if the buffer is too small for them. Extras that don't fit are dropped.
static jint native_snapshot(JNIEnv* env, jclass cls, jlong handle, jobject buffer) {
  (void)cls;
  MottyTerminal* m = (MottyTerminal*)(intptr_t)handle;
  int32_t* out = (*env)->GetDirectBufferAddress(env, buffer);
  jlong capacity_bytes = (*env)->GetDirectBufferCapacity(env, buffer);
  if (!out || capacity_bytes < 0) return 0;
  size_t capacity = (size_t)capacity_bytes / sizeof(int32_t);

  if (ghostty_render_state_update(m->render_state, m->terminal) != GHOSTTY_SUCCESS) return 0;

  uint16_t cols = 0;
  uint16_t rows = 0;
  ghostty_render_state_get(m->render_state, GHOSTTY_RENDER_STATE_DATA_COLS, &cols);
  ghostty_render_state_get(m->render_state, GHOSTTY_RENDER_STATE_DATA_ROWS, &rows);
  size_t cell_count = (size_t)cols * rows;
  size_t needed = SNAP_HEADER_INTS + cell_count * SNAP_CELL_INTS;
  if (capacity < needed) return -(jint)needed;
  memset(out, 0, needed * sizeof(int32_t));

  GhosttyRenderStateColors colors = GHOSTTY_INIT_SIZED(GhosttyRenderStateColors);
  ghostty_render_state_get(m->render_state, GHOSTTY_RENDER_STATE_DATA_COLORS, &colors);
  GhosttyRenderStateCursor cursor = GHOSTTY_INIT_SIZED(GhosttyRenderStateCursor);
  ghostty_render_state_get(m->render_state, GHOSTTY_RENDER_STATE_DATA_CURSOR, &cursor);
  bool at_bottom = true;
  ghostty_terminal_get(m->terminal, GHOSTTY_TERMINAL_DATA_VIEWPORT_ACTIVE, &at_bottom);

  out[SNAP_COLS] = cols;
  out[SNAP_ROWS] = rows;
  out[SNAP_DEFAULT_BG] = pack_rgb(colors.background);
  out[SNAP_DEFAULT_FG] = pack_rgb(colors.foreground);
  out[SNAP_CURSOR_COLOR] = colors.cursor_has_value ? pack_rgb(colors.cursor) : -1;
  int32_t cursor_flags = (int32_t)cursor.visual_style << CURSOR_STYLE_SHIFT;
  if (cursor.visible && cursor.viewport_has_value) {
    cursor_flags |= CURSOR_VISIBLE;
    out[SNAP_CURSOR_X] = cursor.viewport_x;
    out[SNAP_CURSOR_Y] = cursor.viewport_y;
    if (cursor.wide_tail) cursor_flags |= CURSOR_WIDE_TAIL;
  }
  if (cursor.blinking) cursor_flags |= CURSOR_BLINKING;
  out[SNAP_CURSOR_FLAGS] = cursor_flags;
  out[SNAP_VIEWPORT_AT_BOTTOM] = at_bottom ? 1 : 0;

  size_t extras = needed;
  ghostty_render_state_get(m->render_state, GHOSTTY_RENDER_STATE_DATA_ROW_ITERATOR, &m->row_iterator);
  uint16_t y = 0;
  while (y < rows && ghostty_render_state_row_iterator_next(m->row_iterator)) {
    ghostty_render_state_row_get(m->row_iterator, GHOSTTY_RENDER_STATE_ROW_DATA_CELLS, &m->row_cells);

    GhosttyRenderStateRowSelection selection = GHOSTTY_INIT_SIZED(GhosttyRenderStateRowSelection);
    bool has_selection = ghostty_render_state_row_get(m->row_iterator, GHOSTTY_RENDER_STATE_ROW_DATA_SELECTION,
                                                      &selection) == GHOSTTY_SUCCESS;

    uint16_t x = 0;
    while (x < cols && ghostty_render_state_row_cells_next(m->row_cells)) {
      size_t index = (size_t)y * cols + x;
      int32_t* cell = out + SNAP_HEADER_INTS + index * SNAP_CELL_INTS;
      int32_t flags = 0;

      GhosttyCell raw = 0;
      ghostty_render_state_row_cells_get(m->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_RAW, &raw);
      GhosttyCellWide wide = GHOSTTY_CELL_WIDE_NARROW;
      ghostty_cell_get(raw, GHOSTTY_CELL_DATA_WIDE, &wide);
      flags |= ((int32_t)wide & 0x3) << CELL_WIDE_SHIFT;

      bool styled = false;
      ghostty_render_state_row_cells_get(m->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_HAS_STYLING, &styled);
      if (styled) {
        GhosttyStyle style;
        memset(&style, 0, sizeof(style));
        ghostty_render_state_row_cells_get(m->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_STYLE, &style);
        flags |= style.flags & 0x7FF;
        GhosttyColorRgb fg;
        if (ghostty_render_state_row_cells_get(m->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_FG_COLOR, &fg) ==
            GHOSTTY_SUCCESS) {
          cell[1] = pack_rgb(fg);
          flags |= CELL_HAS_FG;
        }
      }
      GhosttyColorRgb bg;
      if (ghostty_render_state_row_cells_get(m->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_BG_COLOR, &bg) ==
          GHOSTTY_SUCCESS) {
        cell[2] = pack_rgb(bg);
        flags |= CELL_HAS_BG;
      }

      uint32_t grapheme_len = 0;
      ghostty_render_state_row_cells_get(m->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_GRAPHEMES_LEN,
                                         &grapheme_len);
      if (grapheme_len > 0) {
        uint32_t codepoints[16];
        GhosttyCodepointBuffer graphemes = {.ptr = codepoints, .cap = 16};
        ghostty_render_state_row_cells_get(m->row_cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_GRAPHEMES_BUF,
                                           &graphemes);
        size_t n = graphemes.len < graphemes.cap ? graphemes.len : graphemes.cap;
        cell[0] = n > 0 ? (int32_t)codepoints[0] : 0;
        if (n > 1 && extras + 2 + (n - 1) <= capacity) {
          out[extras++] = (int32_t)index;
          out[extras++] = (int32_t)(n - 1);
          for (size_t i = 1; i < n; i++) out[extras++] = (int32_t)codepoints[i];
          flags |= CELL_HAS_EXTRA;
        }
      }

      if (has_selection && x >= selection.start_x && x <= selection.end_x) flags |= CELL_SELECTED;
      cell[3] = flags;
      x++;
    }
    y++;
  }

  out[SNAP_EXTRAS_START] = (int32_t)needed;
  out[SNAP_EXTRAS_LEN] = (int32_t)(extras - needed);
  ghostty_render_state_clean(m->render_state);
  return (jint)extras;
}

static jstring native_version(JNIEnv* env, jclass cls) {
  (void)cls;
  return (*env)->NewStringUTF(env, GHOSTTY_VT_VERSION);
}

static const JNINativeMethod NATIVE_METHODS[] = {
    {"nativeVersion", "()Ljava/lang/String;", (void*)native_version},
    {"nativeCreate", "(II)J", (void*)native_create},
    {"nativeDestroy", "(J)V", (void*)native_destroy},
    {"nativeWrite", "(J[BII)[B", (void*)native_write},
    {"nativeResize", "(JIIII)V", (void*)native_resize},
    {"nativeScroll", "(JI)V", (void*)native_scroll},
    {"nativeScrollToBottom", "(J)V", (void*)native_scroll_to_bottom},
    {"nativeEncodeKey", "(JIILjava/lang/String;)[B", (void*)native_encode_key},
    {"nativeSetColors", "(JIII[I)V", (void*)native_set_colors},
    {"nativeSnapshot", "(JLjava/nio/ByteBuffer;)I", (void*)native_snapshot},
    {"nativeTakeClipboard", "(J)[B", (void*)native_take_clipboard},
    {"nativeTakeClipboardDropped", "(J)I", (void*)native_take_clipboard_dropped},
    {"nativeSelectWord", "(JII)Z", (void*)native_select_word},
    {"nativeMoveSelection", "(JIII)I", (void*)native_move_selection},
    {"nativeSelectionBounds", "(J[I)Z", (void*)native_selection_bounds},
    {"nativeClearSelection", "(J)V", (void*)native_clear_selection},
    {"nativeSelectionText", "(J)[B", (void*)native_selection_text},
    {"nativeMouseTracking", "(J)Z", (void*)native_mouse_tracking},
    {"nativeMouseWheel", "(JIFFII)[B", (void*)native_mouse_wheel},
    {"nativeMouseClick", "(JFFII)[B", (void*)native_mouse_click},
    {"nativePaste", "(J[BZ)[B", (void*)native_paste},
};

JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void* reserved) {
  (void)reserved;
  JNIEnv* env = NULL;
  if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
  jclass cls = (*env)->FindClass(env, "dev/motty/terminal/GhosttyNative");
  if (!cls) return JNI_ERR;
  jint count = (jint)(sizeof(NATIVE_METHODS) / sizeof(NATIVE_METHODS[0]));
  if ((*env)->RegisterNatives(env, cls, NATIVE_METHODS, count) != JNI_OK) return JNI_ERR;
  return JNI_VERSION_1_6;
}
