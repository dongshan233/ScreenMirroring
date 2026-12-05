package com.example.mirror.capture.system

import com.example.mirror.core.api.Consent
import com.example.mirror.core.api.ConsentRepository

/** system 形态：平台签名 + CAPTURE_VIDEO_OUTPUT，不需要任何用户授权（§3.1）。 */
class NoOpConsentRepository : ConsentRepository {
    override val needsUserConsent: Boolean = false
    override suspend fun await(): Consent = Consent.NotRequired
    override fun deliver(consent: Consent) = Unit
    override fun clear() = Unit
}
