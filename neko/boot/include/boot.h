#ifndef NKSU_BOOT_H
#define NKSU_BOOT_H

#ifdef __cplusplus
extern "C" {
#endif

/*
 * ABI must stay in sync with neko/boot/src/lib.rs::nksu_boot_patch_init_boot.
 * Returns 0 on success and -1 on failure. On failure *err_out receives a
 * heap-allocated NUL-terminated message that the caller must release with
 * nksu_boot_free_string(); on success *err_out is set to NULL.
 * err_out must be a valid pointer to a char* (it is written on entry), and
 * may not be NULL.
 */
int nksu_boot_patch_init_boot(const char *image_path, const char *module_path,
                              const char *init_path, const char *output_path,
                              char **err_out);
void nksu_boot_free_string(char *s);

#ifdef __cplusplus
} /* extern "C" */
#endif
#endif