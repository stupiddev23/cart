package dev.cart.utils;

/** Which of the two shield lists decides the block that may be placed. */
public enum ShieldMode {
    /** Only the blocks on the whitelist, in list order; an empty whitelist means any full block. */
    Whitelist,
    /** Any full block that is not on the blacklist. */
    Blacklist
}
