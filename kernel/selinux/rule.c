// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * SELinux policy mutation engine.
 *
 * Every public operation mutates the working policy installed by
 * sepolicy_dup_and_apply().  The semantics and coverage follow KernelSU's
 * sepolicy engine: allow/deny/auditallow/dontaudit, ioctl xperms, type and
 * attribute creation/association, permissive/enforce, type_transition /
 * type_change / type_member and filename transitions.
 *
 * Locking matches security/selinux/ss/services.c:
 *   - mutations hold selinux_state.policy_mutex,
 *   - the policy pointer is read with rcu_dereference_protected(),
 *   - successful changes publish one generation via rule_mark_dirty().
 *
 * On pre-5.7 kernels the policy lock is a spinlock and mutations allocate, so
 * each mutation works on a private cloned policydb which a batch installs with
 * one short write-locked pointer swap.
 */

#include "klog.h"
#include "guards.h"

#include <linux/atomic.h>
#include <linux/errno.h>
#include <linux/kernel.h>
#include <linux/mm.h>
#include <linux/mutex.h>
#include <linux/rcupdate.h>
#include <linux/slab.h>
#include <linux/spinlock.h>
#include <linux/string.h>
#include <linux/stringhash.h>
#include <linux/version.h>

#include "security.h"
#include "ss/avtab.h"
#include "ss/conditional.h"
#include "ss/constraint.h"
#include "ss/ebitmap.h"
#include "ss/hashtab.h"
#include "ss/policydb.h"
#include "ss/services.h"
#include "ss/symtab.h"

#include "avc.h"
#include "avc_ss.h"
#include "xfrm.h"

#include "selinux/policy.h"
#include "selinux/rule.h"

/* Last: redirects unexported symbols through the compat pointers. */
#include "lib/symbol/symbol_compat.h"

static struct policydb *rule_live_pdb(void)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	struct selinux_policy *pol;

	pol = rcu_dereference_protected(selinux_state.policy,
					lockdep_is_held(&selinux_state.policy_mutex));
	return pol ? &pol->policydb : NULL;
#else
	return selinux_state.ss ? &selinux_state.ss->policydb : NULL;
#endif
}

/* ---- avtab helpers ---- */

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
#define for_each_htable(htab, cur)               \
	for (int _i = 0; _i < (htab).size; _i++) \
		for (cur = (htab).htable[_i]; cur; cur = cur->next)
#else
/* 4.9 struct symtab holds a pointer to its hashtab. */
#define for_each_htable(htab, cur)                \
	for (int _i = 0; _i < (htab)->size; _i++) \
		for (cur = (htab)->htable[_i]; cur; cur = cur->next)
#endif

static struct avtab_node *avtab_bucket(struct avtab *tab, u32 i)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	return tab->htable[i];
#else
	return flex_array_get_ptr(tab->htable, i);
#endif
}

static int rule_get_avtab_node(struct policydb *db, struct avtab_key *key,
			       struct avtab_extended_perms *xperms, struct avtab_node **out)
{
	struct avtab_node *node;

	if (key->specified & AVTAB_XPERMS) {
		bool match = false;

		node = avtab_search_node(&db->te_avtab, key);
		while (node) {
			if (node->datum.u.xperms->specified == xperms->specified &&
			    node->datum.u.xperms->driver == xperms->driver) {
				match = true;
				break;
			}
			node = avtab_search_node_next(node, key->specified);
		}
		if (!match)
			node = NULL;
	} else {
		node = avtab_search_node(&db->te_avtab, key);
	}

	if (!node) {
		struct avtab_datum datum = {};

		if (key->specified & AVTAB_XPERMS) {
			struct avtab_extended_perms *copy;

			copy = kmemdup(xperms, sizeof(*copy), GFP_KERNEL);
			if (!copy)
				return -ENOMEM;
			datum.u.xperms = copy;
		} else {
			datum.u.data = key->specified == AVTAB_AUDITDENY ? ~0U : 0U;
		}

		node = avtab_insert_nonunique(&db->te_avtab, key, &datum);
		if (!node) {
			if (key->specified & AVTAB_XPERMS)
				kfree(datum.u.xperms);
			return -ENOMEM;
		}

		db->len += sizeof(struct avtab_key) + sizeof(struct avtab_datum);
		if (key->specified & AVTAB_XPERMS)
			db->len += sizeof(xperms->specified) + sizeof(xperms->driver) +
				   sizeof(xperms->perms.p);
	}

	*out = node;
	return 0;
}

static bool rule_node_redundant(const struct avtab_node *node)
{
	if (node->key.specified & AVTAB_XPERMS)
		return node->datum.u.xperms == NULL;
	if (!(node->key.specified & AVTAB_AV))
		return false;
	if (node->key.specified & AVTAB_AUDITDENY)
		return node->datum.u.data == ~0U;
	return node->datum.u.data == 0U;
}

static int rule_remove_avtab_node(struct policydb *db, struct avtab_node *node)
{
	int shrink = sizeof(node->key.source_type) + sizeof(node->key.target_type) +
		     sizeof(node->key.target_class) + sizeof(node->key.specified);
	struct avtab removed = {};
	struct avtab_node *n, *prev;
	int i, ret;

	ret = avtab_alloc(&removed, 1);
	if (ret)
		return ret;

	for (i = 0; i < db->te_avtab.nslot; i++) {
		prev = NULL;
		for (n = avtab_bucket(&db->te_avtab, i); n; prev = n, n = n->next) {
			if (n != node)
				continue;

			if (prev)
				prev->next = n->next;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
			else
				db->te_avtab.htable[i] = n->next;
#else
			else
				flex_array_put_ptr(db->te_avtab.htable, i, n->next, GFP_ATOMIC);
#endif

			if (db->te_avtab.nel > 0)
				db->te_avtab.nel--;

			if (n->key.specified & AVTAB_XPERMS)
				shrink += sizeof(n->datum.u.xperms->specified) +
					  sizeof(n->datum.u.xperms->driver) +
					  sizeof(n->datum.u.xperms->perms.p);
			else
				shrink += sizeof(n->datum.u.data);

			n->next = NULL;
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
			removed.htable[0] = n;
#else
			flex_array_put_ptr(removed.htable, 0, n, GFP_ATOMIC);
#endif
			removed.nel = 1;
			avtab_destroy(&removed);
			if (db->len >= (unsigned int)shrink)
				db->len -= shrink;
			return 0;
		}
	}

	avtab_destroy(&removed);
	return -ENOENT;
}

/*
 * invert adds rules for AUDITDENY (dontaudit clears the audit bit); for all
 * other effects it removes/inverts a previously added rule.
 */
static inline bool rule_strip_av(int effect, bool invert)
{
	return (effect == AVTAB_AUDITDENY) == !invert;
}

static int rule_add_raw(struct policydb *db, struct type_datum *src, struct type_datum *tgt,
			struct class_datum *cls, struct perm_datum *perm, int effect, bool invert)
{
	int ret = 0, err = 0;

	if (src == NULL) {
		struct hashtab_node *node;

		for_each_htable(db->p_types.table, node)
		{
			struct type_datum *type = node->datum;

			if (!rule_strip_av(effect, invert) && !type->attribute)
				continue;
			err = rule_add_raw(db, type, tgt, cls, perm, effect, invert);
			if (err && !ret)
				ret = err;
		}
	} else if (tgt == NULL) {
		struct hashtab_node *node;

		for_each_htable(db->p_types.table, node)
		{
			struct type_datum *type = node->datum;

			if (!rule_strip_av(effect, invert) && !type->attribute)
				continue;
			err = rule_add_raw(db, src, type, cls, perm, effect, invert);
			if (err && !ret)
				ret = err;
		}
	} else if (cls == NULL) {
		struct hashtab_node *node;

		for_each_htable(db->p_classes.table, node)
		{
			err = rule_add_raw(db, src, tgt, node->datum, perm, effect, invert);
			if (err && !ret)
				ret = err;
		}
	} else {
		struct avtab_key key;
		struct avtab_node *node;

		key.source_type = src->value;
		key.target_type = tgt->value;
		key.target_class = cls->value;
		key.specified = effect;

		if (invert && effect != AVTAB_AUDITDENY) {
			node = avtab_search_node(&db->te_avtab, &key);
			if (!node)
				return 0;
		} else {
			ret = rule_get_avtab_node(db, &key, NULL, &node);
			if (ret)
				return ret;
		}

		if (invert) {
			if (perm)
				node->datum.u.data &= ~(1U << (perm->value - 1));
			else
				node->datum.u.data = 0U;
		} else {
			if (perm)
				node->datum.u.data |= 1U << (perm->value - 1);
			else
				node->datum.u.data = ~0U;
		}

		if (rule_node_redundant(node))
			ret = rule_remove_avtab_node(db, node);
	}

	return ret;
}

static int rule_add(struct policydb *db, const char *s, const char *t, const char *c, const char *p,
		    int effect, bool invert)
{
	struct type_datum *src = NULL, *tgt = NULL;
	struct class_datum *cls = NULL;
	struct perm_datum *perm = NULL;

	if (s && !(src = symtab_search(&db->p_types, s)))
		return -ENOENT;
	if (t && !(tgt = symtab_search(&db->p_types, t)))
		return -ENOENT;
	if (c && !(cls = symtab_search(&db->p_classes, c)))
		return -ENOENT;
	if (p) {
		if (!cls)
			return -EINVAL;
		perm = symtab_search(&cls->permissions, p);
		if (!perm && cls->comdatum)
			perm = symtab_search(&cls->comdatum->permissions, p);
		if (!perm)
			return -ENOENT;
	}

	return rule_add_raw(db, src, tgt, cls, perm, effect, invert);
}

/* ---- extended permissions ---- */

static int hex_nibble(char c)
{
	if (c >= '0' && c <= '9')
		return c - '0';
	if (c >= 'a' && c <= 'f')
		return c - 'a' + 10;
	if (c >= 'A' && c <= 'F')
		return c - 'A' + 10;
	return -1;
}

static int parse_hex_u16(const char *s, const char *end, u16 *out)
{
	unsigned int val = 0;
	int digits = 0;

	if (end - s >= 2 && s[0] == '0' && (s[1] == 'x' || s[1] == 'X'))
		s += 2;
	while (s < end) {
		int d = hex_nibble(*s++);

		if (d < 0)
			return -EINVAL;
		val = (val << 4) | (unsigned int)d;
		if (val > 0xffff)
			return -ERANGE;
		digits++;
	}
	if (!digits)
		return -EINVAL;
	*out = (u16)val;
	return 0;
}

static int parse_xperm_range(const char *range, u16 *low, u16 *high)
{
	const char *dash, *end;
	int ret;

	if (!range || !*range) {
		*low = 0;
		*high = 0xffff;
		return 0;
	}

	end = range + strlen(range);
	dash = strchr(range, '-');
	if (dash) {
		ret = parse_hex_u16(range, dash, low);
		if (ret)
			return ret;
		ret = parse_hex_u16(dash + 1, end, high);
		if (ret)
			return ret;
		if (*low > *high)
			return -EINVAL;
	} else {
		ret = parse_hex_u16(range, end, low);
		if (ret)
			return ret;
		*high = *low;
	}
	return 0;
}

static inline u32 ioctl_driver(u32 x)
{
	return (x >> 8) & 0xFF;
}

static inline u32 ioctl_func(u32 x)
{
	return x & 0xFF;
}

static void xperm_set(u32 x, u32 *p)
{
	p[x >> 5] |= 1U << (x & 0x1f);
}

static void xperm_clear(u32 x, u32 *p)
{
	p[x >> 5] &= ~(1U << (x & 0x1f));
}

static int rule_find_xperm_node(struct policydb *db, struct avtab_key *key,
				struct avtab_extended_perms *xperms, struct avtab_node **out)
{
	struct avtab_node *node;

	node = avtab_search_node(&db->te_avtab, key);
	while (node) {
		if (node->datum.u.xperms && node->datum.u.xperms->specified == xperms->specified &&
		    node->datum.u.xperms->driver == xperms->driver) {
			*out = node;
			return 0;
		}
		node = avtab_search_node_next(node, key->specified);
	}
	*out = NULL;
	return 0;
}

static int rule_add_xperm_raw(struct policydb *db, struct type_datum *src, struct type_datum *tgt,
			      struct class_datum *cls, u16 low, u16 high, int effect, bool invert)
{
	int ret = 0, err = 0;

	if (src == NULL) {
		struct hashtab_node *node;

		for_each_htable(db->p_types.table, node)
		{
			struct type_datum *type = node->datum;

			if (!type->attribute)
				continue;
			err = rule_add_xperm_raw(db, type, tgt, cls, low, high, effect, invert);
			if (err && !ret)
				ret = err;
		}
	} else if (tgt == NULL) {
		struct hashtab_node *node;

		for_each_htable(db->p_types.table, node)
		{
			struct type_datum *type = node->datum;

			if (!type->attribute)
				continue;
			err = rule_add_xperm_raw(db, src, type, cls, low, high, effect, invert);
			if (err && !ret)
				ret = err;
		}
	} else if (cls == NULL) {
		struct hashtab_node *node;

		for_each_htable(db->p_classes.table, node)
		{
			err = rule_add_xperm_raw(db, src, tgt, node->datum, low, high, effect,
						 invert);
			if (err && !ret)
				ret = err;
		}
	} else {
		struct avtab_extended_perms xperms;
		struct avtab_key key;
		struct avtab_node *node = NULL;
		u32 mask[ARRAY_SIZE(xperms.perms.p)] = {};
		int i;

		key.source_type = src->value;
		key.target_type = tgt->value;
		key.target_class = cls->value;
		key.specified = effect;

		memset(&xperms, 0, sizeof(xperms));
		if (ioctl_driver(low) != ioctl_driver(high)) {
			xperms.specified = AVTAB_XPERMS_IOCTLDRIVER;
			xperms.driver = 0;
			for (i = ioctl_driver(low); i <= ioctl_driver(high); i++)
				xperm_set(i, mask);
		} else {
			xperms.specified = AVTAB_XPERMS_IOCTLFUNCTION;
			xperms.driver = ioctl_driver(low);
			for (i = ioctl_func(low); i <= ioctl_func(high); i++)
				xperm_set(i, mask);
		}

		if (invert) {
			ret = rule_find_xperm_node(db, &key, &xperms, &node);
			if (ret || !node)
				return ret;
			for (i = 0; i < ARRAY_SIZE(mask); i++)
				node->datum.u.xperms->perms.p[i] &= ~mask[i];
			return 0;
		}

		for (i = 0; i < ARRAY_SIZE(mask); i++)
			xperms.perms.p[i] = mask[i];

		ret = rule_get_avtab_node(db, &key, &xperms, &node);
		if (ret)
			return ret;
		for (i = 0; i < ARRAY_SIZE(mask); i++)
			node->datum.u.xperms->perms.p[i] |= mask[i];
	}

	return ret;
}

static int rule_add_xperm(struct policydb *db, const char *s, const char *t, const char *c,
			  const char *range, int effect, bool invert)
{
	struct type_datum *src = NULL, *tgt = NULL;
	struct class_datum *cls = NULL;
	u16 low, high;
	int ret;

	if (s && !(src = symtab_search(&db->p_types, s)))
		return -ENOENT;
	if (t && !(tgt = symtab_search(&db->p_types, t)))
		return -ENOENT;
	if (c && !(cls = symtab_search(&db->p_classes, c)))
		return -ENOENT;

	ret = parse_xperm_range(range, &low, &high);
	if (ret)
		return ret;

	return rule_add_xperm_raw(db, src, tgt, cls, low, high, effect, invert);
}

/* ---- type rules and filename transitions ---- */

static int rule_add_type(struct policydb *db, const char *s, const char *t, const char *c,
			 const char *d, int effect)
{
	struct type_datum *src, *tgt, *def;
	struct class_datum *cls;
	struct avtab_key key;
	struct avtab_node *node;
	int ret;

	if (!s || !t || !c || !d)
		return -EINVAL;
	if (!(src = symtab_search(&db->p_types, s)))
		return -ENOENT;
	if (!(tgt = symtab_search(&db->p_types, t)))
		return -ENOENT;
	if (!(cls = symtab_search(&db->p_classes, c)))
		return -ENOENT;
	if (!(def = symtab_search(&db->p_types, d)))
		return -ENOENT;

	key.source_type = src->value;
	key.target_type = tgt->value;
	key.target_class = cls->value;
	key.specified = effect;

	ret = rule_get_avtab_node(db, &key, NULL, &node);
	if (ret)
		return ret;
	node->datum.u.data = def->value;
	return 0;
}

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 9, 0)
static u32 filenametr_hash(const void *k)
{
	const struct filename_trans_key *ft = k;
	unsigned long hash = ft->ttype ^ ft->tclass;
	unsigned int i = 0;
	unsigned char focus;

	while ((focus = ft->name[i++]))
		hash = partial_name_hash(focus, hash);
	return hash;
}

static int filenametr_cmp(const void *k1, const void *k2)
{
	const struct filename_trans_key *a = k1, *b = k2;
	int v = a->ttype - b->ttype;

	if (!v)
		v = a->tclass - b->tclass;
	if (!v)
		v = strcmp(a->name, b->name);
	return v;
}

static const struct hashtab_key_params filenametr_key_params = {
	.hash = filenametr_hash,
	.cmp = filenametr_cmp,
};

/*
 * hashtab_insert() is a static inline that dereferences the unexported
 * __hashtab_insert; reimplement it here so the module only depends on the
 * pointer resolved at load time.
 */
static int nksu_hashtab_insert(struct hashtab *h, void *key, void *datum,
			       struct hashtab_key_params key_params)
{
	u32 hvalue;
	struct hashtab_node *prev, *cur;

	cond_resched();

	if (!h->size || h->nel == HASHTAB_MAX_NODES)
		return -EINVAL;

	hvalue = key_params.hash(key) & (h->size - 1);
	prev = NULL;
	cur = h->htable[hvalue];
	while (cur) {
		int cmp = key_params.cmp(key, cur->key);

		if (cmp == 0)
			return -EEXIST;
		if (cmp < 0)
			break;
		prev = cur;
		cur = cur->next;
	}

	return __hashtab_insert(h, prev ? &prev->next : &h->htable[hvalue], key, datum);
}

static int rule_add_filename_trans(struct policydb *db, const char *s, const char *t, const char *c,
				   const char *d, const char *o)
{
	struct type_datum *src, *tgt, *def;
	struct class_datum *cls;
	struct filename_trans_key key;
	struct filename_trans_key *new_key = NULL;
	struct filename_trans_datum *head, *trans, *target = NULL, *same = NULL;
	int ret;

	if (!s || !t || !c || !d || !o)
		return -EINVAL;
	if (!(src = symtab_search(&db->p_types, s)))
		return -ENOENT;
	if (!(tgt = symtab_search(&db->p_types, t)))
		return -ENOENT;
	if (!(cls = symtab_search(&db->p_classes, c)))
		return -ENOENT;
	if (!(def = symtab_search(&db->p_types, d)))
		return -ENOENT;

	key.ttype = tgt->value;
	key.tclass = cls->value;
	key.name = (char *)o;

	head = policydb_filenametr_search(db, &key);
	for (trans = head; trans; trans = trans->next) {
		if (ebitmap_get_bit(&trans->stypes, src->value - 1)) {
			same = trans;
			if (trans->otype == def->value)
				return 0;
		}
		if (trans->otype == def->value)
			target = trans;
	}

	ret = ebitmap_set_bit(&db->filename_trans_ttypes, key.ttype, 1);
	if (ret)
		return ret;

	/* Move the source type to the datum for the requested result type. */
	if (target) {
		ret = ebitmap_set_bit(&target->stypes, src->value - 1, 1);
		if (ret)
			return ret;
		if (same)
			ebitmap_set_bit(&same->stypes, src->value - 1, 0);
		db->compat_filename_trans_count++;
		return 0;
	}

	trans = kzalloc(sizeof(*trans), GFP_KERNEL);
	if (!trans)
		return -ENOMEM;
	ebitmap_init(&trans->stypes);
	trans->otype = def->value;
	ret = ebitmap_set_bit(&trans->stypes, src->value - 1, 1);
	if (ret) {
		kfree(trans);
		return ret;
	}

	if (head) {
		for (target = head; target->next; target = target->next)
			;
		target->next = trans;
	} else {
		new_key = kzalloc(sizeof(*new_key), GFP_KERNEL);
		if (!new_key) {
			ebitmap_destroy(&trans->stypes);
			kfree(trans);
			return -ENOMEM;
		}
		*new_key = key;
		new_key->name = kstrdup(key.name, GFP_KERNEL);
		if (!new_key->name) {
			kfree(new_key);
			ebitmap_destroy(&trans->stypes);
			kfree(trans);
			return -ENOMEM;
		}

		ret = nksu_hashtab_insert(&db->filename_trans, new_key, trans,
					  filenametr_key_params);
		if (ret) {
			kfree(new_key->name);
			kfree(new_key);
			ebitmap_destroy(&trans->stypes);
			kfree(trans);
			return ret;
		}
	}

	if (same)
		ebitmap_set_bit(&same->stypes, src->value - 1, 0);
	db->compat_filename_trans_count++;
	return 0;
}
#else
/*
 * Pre-5.9 kernels keep filename transitions in a plain hashtab keyed by the
 * full (stype, ttype, tclass, name) tuple with a single otype datum.
 */
static int rule_add_filename_trans(struct policydb *db, const char *s, const char *t, const char *c,
				   const char *d, const char *o)
{
	struct type_datum *src, *tgt, *def;
	struct class_datum *cls;
	struct filename_trans *key;
	struct filename_trans_datum *datum;
	int rc;

	if (!s || !t || !c || !d || !o)
		return -EINVAL;
	if (!(src = symtab_search(&db->p_types, s)))
		return -ENOENT;
	if (!(tgt = symtab_search(&db->p_types, t)))
		return -ENOENT;
	if (!(cls = symtab_search(&db->p_classes, c)))
		return -ENOENT;
	if (!(def = symtab_search(&db->p_types, d)))
		return -ENOENT;

	key = kzalloc(sizeof(*key), GFP_KERNEL);
	if (!key)
		return -ENOMEM;
	key->stype = src->value;
	key->ttype = tgt->value;
	key->tclass = cls->value;
	key->name = kstrdup(o, GFP_KERNEL);
	if (!key->name) {
		kfree(key);
		return -ENOMEM;
	}

	datum = hashtab_search(db->filename_trans, key);
	if (datum) {
		datum->otype = def->value;
		kfree(key->name);
		kfree(key);
		return 0;
	}

	datum = kzalloc(sizeof(*datum), GFP_KERNEL);
	if (!datum) {
		kfree(key->name);
		kfree(key);
		return -ENOMEM;
	}
	datum->otype = def->value;

	rc = hashtab_insert(db->filename_trans, key, datum);
	if (rc) {
		kfree(datum);
		kfree(key->name);
		kfree(key);
		return rc;
	}

	rc = ebitmap_set_bit(&db->filename_trans_ttypes, key->ttype, 1);
	if (rc)
		return rc;
	return 0;
}
#endif

/* ---- type / attribute / type state ---- */

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
static int rule_add_type_datum(struct policydb *db, const char *type_name, bool attr)
{
	struct type_datum *type;
	struct ebitmap *attr_map, *old_attr_map;
	struct type_datum **val_to_struct, **old_val_to_struct;
	char **val_to_name, **old_val_to_name;
	u32 value;
	char *key;
	int i, ret;

	if (symtab_search(&db->p_types, type_name))
		return 0;

	value = db->p_types.nprim + 1;

	/* Allocate everything up front so a failed add is a no-op. */
	type = kzalloc(sizeof(*type), GFP_KERNEL);
	key = kstrdup(type_name, GFP_KERNEL);
	attr_map = kvmalloc_array(value, sizeof(*attr_map), GFP_KERNEL);
	val_to_struct = kvmalloc_array(value, sizeof(*val_to_struct), GFP_KERNEL);
	val_to_name = kvmalloc_array(value, sizeof(*val_to_name), GFP_KERNEL);
	if (!type || !key || !attr_map || !val_to_struct || !val_to_name) {
		ret = -ENOMEM;
		goto err_free;
	}

	ret = symtab_insert(&db->p_types, key, type);
	if (ret)
		goto err_free;

	/* Commit: from here on the arrays are replaced atomically. */
	memcpy(attr_map, db->type_attr_map_array, (value - 1) * sizeof(*attr_map));
	memcpy(val_to_struct, db->type_val_to_struct, (value - 1) * sizeof(*val_to_struct));
	memcpy(val_to_name, db->sym_val_to_name[SYM_TYPES], (value - 1) * sizeof(*val_to_name));

	old_attr_map = db->type_attr_map_array;
	old_val_to_struct = db->type_val_to_struct;
	old_val_to_name = db->sym_val_to_name[SYM_TYPES];

	db->type_attr_map_array = attr_map;
	db->type_val_to_struct = val_to_struct;
	db->sym_val_to_name[SYM_TYPES] = val_to_name;
	db->p_types.nprim = value;

	type->primary = 1;
	type->value = value;
	type->attribute = attr;

	ebitmap_init(&db->type_attr_map_array[value - 1]);
	if (ebitmap_set_bit(&db->type_attr_map_array[value - 1], value - 1, 1))
		ret = -ENOMEM;
	db->type_val_to_struct[value - 1] = type;
	db->sym_val_to_name[SYM_TYPES][value - 1] = key;

	for (i = 0; i < db->p_roles.nprim; ++i) {
		if (ebitmap_set_bit(&db->role_val_to_struct[i]->types, value - 1, 1) && !ret)
			ret = -ENOMEM;
	}

	/*
	 * SELinux permission checks walk these arrays under RCU without taking
	 * policy_mutex.  Keep the old arrays alive until a grace period has
	 * passed before freeing them.
	 */
	synchronize_rcu();
	kvfree(old_attr_map);
	kvfree(old_val_to_struct);
	kvfree(old_val_to_name);

	return ret;

err_free:
	kvfree(attr_map);
	kvfree(val_to_struct);
	kvfree(val_to_name);
	kfree(key);
	kfree(type);
	return ret;
}
#else
static struct flex_array *nksu_flex_grow_ptrs(struct flex_array *old, u32 old_n, u32 new_n)
{
	struct flex_array *fa;
	u32 i;

	fa = flex_array_alloc(sizeof(void *), new_n, GFP_KERNEL | __GFP_ZERO);
	if (!fa)
		return NULL;
	if (flex_array_prealloc(fa, 0, new_n, GFP_KERNEL | __GFP_ZERO)) {
		flex_array_free(fa);
		return NULL;
	}
	if (old) {
		for (i = 0; i < old_n; i++) {
			void *p = flex_array_get_ptr(old, i);

			if (p && flex_array_put_ptr(fa, i, p, GFP_KERNEL)) {
				flex_array_free(fa);
				return NULL;
			}
		}
	}
	return fa;
}

static struct flex_array *nksu_flex_grow_ebitmaps(struct flex_array *old, u32 old_n, u32 new_n)
{
	struct flex_array *fa;
	u32 i;

	fa = flex_array_alloc(sizeof(struct ebitmap), new_n, GFP_KERNEL | __GFP_ZERO);
	if (!fa)
		return NULL;
	if (flex_array_prealloc(fa, 0, new_n, GFP_KERNEL | __GFP_ZERO)) {
		flex_array_free(fa);
		return NULL;
	}
	if (old) {
		for (i = 0; i < old_n; i++) {
			struct ebitmap *e = flex_array_get(old, i);
			struct ebitmap tmp;

			if (!e)
				continue;
			if (ebitmap_cpy(&tmp, e)) {
				u32 j;

				for (j = 0; j < i; j++) {
					struct ebitmap *c = flex_array_get(fa, j);

					if (c)
						ebitmap_destroy(c);
				}
				flex_array_free(fa);
				return NULL;
			}
			if (flex_array_put(fa, i, &tmp, GFP_KERNEL)) {
				u32 j;

				ebitmap_destroy(&tmp);
				for (j = 0; j < i; j++) {
					struct ebitmap *c = flex_array_get(fa, j);

					if (c)
						ebitmap_destroy(c);
				}
				flex_array_free(fa);
				return NULL;
			}
		}
	}
	return fa;
}

static void nksu_flex_free_ebitmaps(struct flex_array *fa, u32 n)
{
	u32 i;

	if (!fa)
		return;
	for (i = 0; i < n; i++) {
		struct ebitmap *e = flex_array_get(fa, i);

		if (e)
			ebitmap_destroy(e);
	}
	flex_array_free(fa);
}

static int rule_add_type_datum(struct policydb *db, const char *type_name, bool attr)
{
	struct flex_array *attr_map, *val_to_struct, *val_to_name;
	struct flex_array *old_attr_map, *old_val_to_struct, *old_val_to_name;
	struct ebitmap *new_map;
	struct type_datum *type;
	u32 value;
	char *key;
	int i, ret;

	if (symtab_search(&db->p_types, type_name))
		return 0;

	value = db->p_types.nprim + 1;

	type = kzalloc(sizeof(*type), GFP_KERNEL);
	key = kstrdup(type_name, GFP_KERNEL);
	attr_map = nksu_flex_grow_ebitmaps(db->type_attr_map_array, value - 1, value);
	val_to_struct = nksu_flex_grow_ptrs(db->type_val_to_struct_array, value - 1, value);
	val_to_name = nksu_flex_grow_ptrs(db->sym_val_to_name[SYM_TYPES], value - 1, value);
	if (!type || !key || !attr_map || !val_to_struct || !val_to_name) {
		ret = -ENOMEM;
		goto err_free;
	}

	ret = symtab_insert(&db->p_types, key, type);
	if (ret)
		goto err_free;

	old_attr_map = db->type_attr_map_array;
	old_val_to_struct = db->type_val_to_struct_array;
	old_val_to_name = db->sym_val_to_name[SYM_TYPES];

	db->type_attr_map_array = attr_map;
	db->type_val_to_struct_array = val_to_struct;
	db->sym_val_to_name[SYM_TYPES] = val_to_name;

	synchronize_rcu();
	nksu_flex_free_ebitmaps(old_attr_map, value - 1);
	flex_array_free(old_val_to_struct);
	flex_array_free(old_val_to_name);

	type->primary = 1;
	type->value = value;
	type->attribute = attr;

	new_map = flex_array_get(db->type_attr_map_array, value - 1);
	if (new_map) {
		ebitmap_init(new_map);
		ebitmap_set_bit(new_map, value - 1, 1);
	}
	flex_array_put_ptr(db->type_val_to_struct_array, value - 1, type, GFP_KERNEL);
	flex_array_put_ptr(db->sym_val_to_name[SYM_TYPES], value - 1, key, GFP_KERNEL);

	for (i = 0; i < db->p_roles.nprim; ++i)
		ebitmap_set_bit(&db->role_val_to_struct[i]->types, value - 1, 1);
	return 0;

err_free:
	nksu_flex_free_ebitmaps(attr_map, value - 1);
	flex_array_free(val_to_struct);
	flex_array_free(val_to_name);
	kfree(key);
	kfree(type);
	return ret;
}
#endif

static int rule_set_type_state(struct policydb *db, const char *type_name, bool permissive)
{
	struct type_datum *type;

	if (type_name == NULL || !*type_name) {
		struct hashtab_node *node;
		int ret = 0;

		for_each_htable(db->p_types.table, node)
		{
			type = node->datum;
			if (ebitmap_set_bit(&db->permissive_map, type->value, permissive) && !ret)
				ret = -ENOMEM;
		}
		return ret;
	}

	type = symtab_search(&db->p_types, type_name);
	if (!type)
		return -ENOENT;
	return ebitmap_set_bit(&db->permissive_map, type->value, permissive);
}

static int rule_add_typeattribute_raw(struct policydb *db, struct type_datum *type,
				      struct type_datum *attr)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	struct ebitmap *sattr = &db->type_attr_map_array[type->value - 1];
#else
	struct ebitmap *sattr = flex_array_get(db->type_attr_map_array, type->value - 1);
#endif
	struct hashtab_node *node;
	struct constraint_node *n;
	struct constraint_expr *e;
	int ret;

	if (!sattr)
		return -EINVAL;
	ret = ebitmap_set_bit(sattr, attr->value - 1, 1);
	if (ret)
		return ret;

	for_each_htable(db->p_classes.table, node)
	{
		struct class_datum *cls = node->datum;

		for (n = cls->constraints; n; n = n->next) {
			for (e = n->expr; e; e = e->next) {
				if (e->expr_type == CEXPR_NAMES && e->type_names &&
				    ebitmap_get_bit(&e->type_names->types, attr->value - 1))
					if (ebitmap_set_bit(&e->names, type->value - 1, 1) && !ret)
						ret = -ENOMEM;
			}
		}
	}
	return ret;
}

static int rule_add_typeattribute(struct policydb *db, const char *type, const char *attr)
{
	struct type_datum *type_d, *attr_d;

	if (!type || !attr)
		return -EINVAL;

	type_d = symtab_search(&db->p_types, type);
	if (!type_d)
		return -ENOENT;
	if (type_d->attribute)
		return -EINVAL;

	attr_d = symtab_search(&db->p_types, attr);
	if (!attr_d)
		return -ENOENT;
	if (!attr_d->attribute)
		return -EINVAL;

	return rule_add_typeattribute_raw(db, type_d, attr_d);
}

/* ---- locks, batches and public API ---- */

static atomic_t rule_batch_depth = ATOMIC_INIT(0);
static atomic_t rule_reset_pending = ATOMIC_INIT(0);

/*
 * Rule mutations never touch the published policy.  Every operation works on
 * a private clone; a batch shares one clone and publishes it once at the end.
 * This matches SELinux's policy-commit model (build off-line, swap the RCU
 * pointer, wait for a grace period, then free the old policy).
 */
static DEFINE_MUTEX(nksu_rule_state_lock);
static unsigned int nksu_rule_batch_level;
static struct task_struct *nksu_rule_batch_owner;

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 7, 0)
static struct policydb *nksu_rule_batch_pdb;

static struct policydb *rule_batch_pdb(void)
{
	if (!nksu_rule_batch_pdb) {
		struct policydb *pdb = nksu_policydb_dup_live();

		if (IS_ERR(pdb))
			return NULL;
		nksu_rule_batch_pdb = pdb;
	}
	return nksu_rule_batch_pdb;
}
#else
static struct selinux_policy *nksu_rule_batch_pol;
#endif

static bool rule_in_batch(void)
{
	return nksu_rule_batch_level && nksu_rule_batch_owner == current;
}

static void rule_mark_dirty(void)
{
	if (rule_in_batch())
		atomic_set(&rule_reset_pending, 1);
	else
		avc_reset();
}

void sepolicy_batch_begin(void)
{
	if (nksu_rule_batch_level && nksu_rule_batch_owner == current) {
		nksu_rule_batch_level++;
	} else {
		mutex_lock(&nksu_rule_state_lock);
		nksu_rule_batch_level = 1;
		nksu_rule_batch_owner = current;
	}
	atomic_inc(&rule_batch_depth);
}

void sepolicy_batch_end(void)
{
	bool outer;

	if (nksu_rule_batch_level)
		nksu_rule_batch_level--;
	outer = nksu_rule_batch_level == 0;
	if (outer) {
#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 7, 0)
		if (nksu_rule_batch_pdb) {
			if (nksu_policydb_install(nksu_rule_batch_pdb))
				pr_err("cannot install updated policy\n");
			nksu_rule_batch_pdb = NULL;
		}
#else
		if (nksu_rule_batch_pol) {
			if (atomic_read(&rule_reset_pending)) {
				int ret = nksu_work_policy_install(nksu_rule_batch_pol);

				if (ret)
					pr_err("cannot install updated policy: %d\n", ret);
			} else {
				nksu_work_policy_free(nksu_rule_batch_pol);
			}
			nksu_rule_batch_pol = NULL;
		}
#endif
		nksu_rule_batch_owner = NULL;
		mutex_unlock(&nksu_rule_state_lock);
	}
	if (atomic_dec_and_test(&rule_batch_depth) && atomic_xchg(&rule_reset_pending, 0))
		avc_reset();
}

#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
#define RULE_LOCK_GET(db)                                            \
	struct policydb *db;                                         \
	struct selinux_policy *__rule_pol = NULL;                    \
	bool __rule_batch = rule_in_batch();                         \
	int __lock_ret;                                              \
	if (__rule_batch) {                                          \
		if (!nksu_rule_batch_pol) {                          \
			struct selinux_policy *__new_pol =           \
				nksu_work_policy_dup();                   \
			if (IS_ERR(__new_pol))                       \
				return PTR_ERR(__new_pol);            \
			nksu_rule_batch_pol = __new_pol;             \
		}                                                    \
		db = &nksu_rule_batch_pol->policydb;                 \
	} else {                                                     \
		mutex_lock(&nksu_rule_state_lock);                   \
		__rule_pol = nksu_work_policy_dup();                 \
		if (IS_ERR(__rule_pol)) {                            \
			__lock_ret = PTR_ERR(__rule_pol);            \
			mutex_unlock(&nksu_rule_state_lock);         \
			return __lock_ret;                           \
		}                                                    \
		db = &__rule_pol->policydb;                          \
	}

#define RULE_UNLOCK(ret)                                             \
	if (!__rule_batch) {                                         \
		if ((ret) == 0) {                                    \
			int __inst = nksu_work_policy_install(__rule_pol); \
			if (__inst)                                  \
				(ret) = __inst;                      \
		} else {                                             \
			nksu_work_policy_free(__rule_pol);           \
		}                                                    \
		mutex_unlock(&nksu_rule_state_lock);                 \
		if ((ret) == 0)                                      \
			rule_mark_dirty();                           \
	} else if ((ret) == 0) {                                     \
		rule_mark_dirty();                                   \
	}
#else
#define RULE_LOCK_GET(db)                                        \
	struct policydb *db;                                     \
	bool __rule_batch = rule_in_batch();                     \
	int __lock_ret;                                          \
	if (__rule_batch) {                                      \
		db = rule_batch_pdb();                           \
		if (!db)                                         \
			return -ENOMEM;                          \
	} else {                                                 \
		mutex_lock(&nksu_rule_state_lock);               \
		db = nksu_policydb_dup_live();                   \
		if (IS_ERR(db)) {                                \
			__lock_ret = PTR_ERR(db);                \
			mutex_unlock(&nksu_rule_state_lock);     \
			return __lock_ret;                       \
		}                                                \
	}

#define RULE_UNLOCK(ret)                                        \
	if (!__rule_batch) {                                    \
		if ((ret) == 0) {                               \
			int __inst = nksu_policydb_install(db); \
			if (__inst)                             \
				(ret) = __inst;                 \
		} else {                                        \
			nksu_policydb_free(db);                 \
		}                                               \
		mutex_unlock(&nksu_rule_state_lock);            \
		if ((ret) == 0)                                 \
			rule_mark_dirty();                      \
	} else if ((ret) == 0) {                                \
		rule_mark_dirty();                              \
	}
#endif

int sepolicy_add_rule(const char *sname, const char *tname, const char *cname, const char *pname,
		      int effect, bool invert)
{
	int ret;

	RULE_LOCK_GET(db);
	ret = rule_add(db, sname, tname, cname, pname, effect, invert);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_add_xperm(const char *s, const char *t, const char *c, const char *range, int effect,
		       bool invert)
{
	int ret;

	RULE_LOCK_GET(db);
	ret = rule_add_xperm(db, s, t, c, range, effect, invert);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_add_type(const char *name)
{
	int ret;

	if (!name || !*name)
		return -EINVAL;
	RULE_LOCK_GET(db);
	ret = rule_add_type_datum(db, name, false);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_add_attribute(const char *name)
{
	int ret;

	if (!name || !*name)
		return -EINVAL;
	RULE_LOCK_GET(db);
	ret = rule_add_type_datum(db, name, true);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_add_typeattribute(const char *type_name, const char *attr_name)
{
	int ret;

	RULE_LOCK_GET(db);
	ret = rule_add_typeattribute(db, type_name, attr_name);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_set_permissive(const char *type_name)
{
	int ret;

	RULE_LOCK_GET(db);
	ret = rule_set_type_state(db, type_name, true);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_set_enforce(const char *type_name)
{
	int ret;

	RULE_LOCK_GET(db);
	ret = rule_set_type_state(db, type_name, false);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_type_exists(const char *type_name)
{
#if LINUX_VERSION_CODE >= KERNEL_VERSION(5, 7, 0)
	struct policydb *db;
	int ret;

	if (!type_name)
		return -EINVAL;
	mutex_lock(&selinux_state.policy_mutex);
	db = rule_live_pdb();
	ret = db ? (symtab_search(&db->p_types, type_name) ? 1 : 0) : -ENOENT;
	mutex_unlock(&selinux_state.policy_mutex);
	return ret;
#else
	int ret;

	if (!type_name)
		return -EINVAL;
	if (!selinux_state.ss)
		return -ENOENT;
	read_lock(&selinux_state.ss->policy_rwlock);
	ret = symtab_search(&selinux_state.ss->policydb.p_types, type_name) ? 1 : 0;
	read_unlock(&selinux_state.ss->policy_rwlock);
	return ret;
#endif
}

int sepolicy_add_type_transition(const char *s, const char *t, const char *c, const char *d,
				 const char *obj)
{
	int ret;

	if (!s || !t || !c || !d)
		return -EINVAL;
	RULE_LOCK_GET(db);
	if (obj)
		ret = rule_add_filename_trans(db, s, t, c, d, obj);
	else
		ret = rule_add_type(db, s, t, c, d, AVTAB_TRANSITION);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_add_type_change(const char *s, const char *t, const char *c, const char *d)
{
	int ret;

	RULE_LOCK_GET(db);
	ret = rule_add_type(db, s, t, c, d, AVTAB_CHANGE);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_add_type_member(const char *s, const char *t, const char *c, const char *d)
{
	int ret;

	RULE_LOCK_GET(db);
	ret = rule_add_type(db, s, t, c, d, AVTAB_MEMBER);
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_add_genfscon(const char *fs_name, const char *path, const char *ctx)
{
	(void)fs_name;
	(void)path;
	(void)ctx;
	return -EOPNOTSUPP;
}

/* Give @sname every permission in @cname (or every class when NULL). */
int sepolicy_allow_all_types(const char *sname, const char *cname)
{
	int ret;
	struct type_datum *src = NULL;
	struct class_datum *cls = NULL;

	RULE_LOCK_GET(db);
	if (sname && *sname && !(src = symtab_search(&db->p_types, sname))) {
		ret = -ENOENT;
		goto out;
	}
	if (cname && *cname && !(cls = symtab_search(&db->p_classes, cname))) {
		ret = -ENOENT;
		goto out;
	}

	ret = rule_add_raw(db, src, NULL, cls, NULL, AVTAB_ALLOWED, false);
	if (!ret)
		ret = rule_add_raw(db, src, NULL, cls, NULL, AVTAB_AUDITDENY, true);
out:
	RULE_UNLOCK(ret);
	return ret;
}

/* Give @sname every permission to every type (basically unconfined). */
int sepolicy_allow_any_any(const char *sname)
{
	int ret;
	struct type_datum *src = NULL;

	RULE_LOCK_GET(db);
	if (sname && *sname && !(src = symtab_search(&db->p_types, sname))) {
		ret = -ENOENT;
		goto out;
	}

	ret = rule_add_raw(db, src, NULL, NULL, NULL, AVTAB_ALLOWED, false);
	if (!ret)
		ret = rule_add_raw(db, src, NULL, NULL, NULL, AVTAB_AUDITDENY, true);
out:
	RULE_UNLOCK(ret);
	return ret;
}

int sepolicy_add_domain(const char *name)
{
	int ret = sepolicy_add_type(name);

	if (ret)
		return ret;
	return sepolicy_add_typeattribute(name, "domain");
}

#ifdef CONFIG_NKSU_DEBUG
/*
 * Debug helper: turn off dontaudit so every denial is audited.
 */
int sepolicy_make_audit(void)
{
	int i, ret;

	RULE_LOCK_GET(db);

	for (i = 0; i < db->te_avtab.nslot; i++) {
		struct avtab_node *node;

		for (node = avtab_bucket(&db->te_avtab, i); node; node = node->next) {
			if (node->key.specified & AVTAB_AUDITDENY)
				node->datum.u.data = ~0U;
		}
	}
	ret = 0;
	RULE_UNLOCK(ret);
	return ret;
}
#endif /* CONFIG_NKSU_DEBUG */
