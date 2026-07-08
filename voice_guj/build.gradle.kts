plugins {
    alias(libs.plugins.android.asset.pack)
}

// On-demand voice model for MMS-TTS (guj). Not shipped in the base install;
// fetched via Play Asset Delivery the first time the user selects this language.
assetPack {
    packName = "voice_guj"
    dynamicDelivery {
        deliveryType = "on-demand"
    }
}
