package ca.nfcvault.app.nfc

/** What a physical tag is, and why its hardware identity can't be reproduced by a phone. */
enum class TagKind(val label: String, val hardwareLimit: String) {
    TYPE1("NFC Forum Type 1", "Type 1 tags use low-level commands that Android doesn't let apps answer."),
    TYPE2(
        "NFC Forum Type 2",
        "Type 2 tags (NTAG, MIFARE Ultralight) are read page by page, below the ISO-DEP layer. Android card emulation only works on top of ISO-DEP, so a phone can't act as a Type 2 tag."
    ),
    TYPE3("NFC Forum Type 3 (FeliCa)", "Type 3 tags use the FeliCa protocol, which this app doesn't emulate."),
    TYPE4("NFC Forum Type 4", "The NDEF content can be shared, but Android picks its own UID, so the original UID can't be copied."),
    TYPE5("NFC Forum Type 5 (ISO 15693)", "Android has no card emulation for NFC-V tags."),
    MIFARE_CLASSIC("MIFARE Classic", "MIFARE Classic uses its own encrypted protocol. Android can't emulate it."),
    ISO_DEP("ISO-DEP smart card", "This is a secure smart card, such as a bank, transit or access card. Its keys can't be read, so it can't be copied."),
    NFC_A("NFC-A tag", "This tag talks below the ISO-DEP layer, which Android can't emulate."),
    NFC_B("NFC-B tag", "Android card emulation can't reproduce a raw NFC-B tag."),
    CREATED("Created in the app", "This tag was made in NFC Vault, so there is no physical tag to copy."),
    UNKNOWN("Unknown tag", "Android didn't report enough about this tag to emulate it.");

    companion object {
        fun of(name: String) = entries.firstOrNull { it.name == name } ?: UNKNOWN

        /**
         * @param techs short technology names, such as "NfcA" or "IsoDep"
         * @param ndefType value of android.nfc.tech.Ndef.getType(), if the tag has NDEF
         * @param sak SAK byte of an NFC-A tag
         */
        fun classify(techs: Collection<String>, ndefType: String?, sak: Int?): TagKind = when {
            "MifareClassic" in techs || ndefType == "com.nxp.ndef.mifareclassic" -> MIFARE_CLASSIC
            ndefType == "org.nfcforum.ndef.type1" -> TYPE1
            ndefType == "org.nfcforum.ndef.type2" || "MifareUltralight" in techs -> TYPE2
            ndefType == "org.nfcforum.ndef.type3" -> TYPE3
            ndefType == "org.nfcforum.ndef.type4" -> TYPE4
            "IsoDep" in techs -> ISO_DEP
            "NfcV" in techs -> TYPE5
            "NfcF" in techs -> TYPE3
            "NfcB" in techs -> NFC_B
            "NfcA" in techs -> if (sak == 0) TYPE2 else NFC_A
            else -> UNKNOWN
        }
    }
}

/** Whether a saved tag can be shared from the phone, with a reason a person can act on. */
data class Compatibility(val canShare: Boolean, val headline: String, val explanation: String) {
    companion object {
        fun check(kind: TagKind, records: List<TagRecord>): Compatibility {
            val usable = records.any { it.tnf != NdefCodec.TNF_EMPTY }
            if (!usable) return Compatibility(false, "Can't be shared", "No NDEF content was found on this tag, so there is nothing to share. ${kind.hardwareLimit}")
            val size = runCatching { NdefCodec.encode(records).size }.getOrElse {
                return Compatibility(false, "Can't be shared", "The saved records are damaged and can't be sent.")
            }
            if (size > Type4.MAX_MESSAGE) return Compatibility(
                false, "Too large to share",
                "This tag holds $size bytes. A Type 4 tag can send ${Type4.MAX_MESSAGE} bytes at most."
            )
            return when (kind) {
                TagKind.TYPE4 -> Compatibility(true, "Content can be shared", "Other phones receive the same NDEF records. The UID will be different, because Android picks its own.")
                TagKind.CREATED -> Compatibility(true, "Content can be shared", "Your phone will act as a Type 4 tag holding these records.")
                else -> Compatibility(true, "Content only, not the tag itself", "Your phone will share these records as a Type 4 tag. It won't be a copy of the original tag. ${kind.hardwareLimit}")
            }
        }
    }
}
