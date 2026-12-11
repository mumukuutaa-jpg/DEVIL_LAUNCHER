/*
 * awt_headless_stub.c
 *
 * The legacy Android.mk built libawt_headless.so as an empty "fake lib for
 * linker": JREUtils.initJavaRuntime() dlopens it (findInLdLibPath) right
 * before libawt_xawt.so, which declares a DT_NEEDED entry on it, so the
 * loader resolves the dependency even though the library contains nothing.
 *
 * CMake refuses to create a library target without sources, so this stub
 * keeps the module linkable. The symbol below is intentionally unused —
 * nothing ever looks anything up inside libawt_headless.so.
 */

void awt_headless_fake_stub(void) {}
