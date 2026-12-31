package com.vabotham.shared

import com.vabotham.core.KntException
import com.vabotham.shared.state.UiMessage
import com.vabotham.shared.state.toUiMessage
import com.vabotham.shared.ui.components.ClientErrorKey
import com.vabotham.shared.ui.components.mapClientErrorCode
import kotlin.test.Test
import kotlin.test.assertEquals

class ErrorMappingTest {
    @Test
    fun mapsServerErrorCodesToTypedKeys() {
        assertEquals(ClientErrorKey.Validation, mapClientErrorCode("validation_error").key)
        assertEquals(ClientErrorKey.Validation, mapClientErrorCode("invalid_timestamp").key)
        assertEquals(ClientErrorKey.BadRequest, mapClientErrorCode("bad_request").key)
        assertEquals(ClientErrorKey.Unauthorized, mapClientErrorCode("unauthorized").key)
        assertEquals(ClientErrorKey.NotFound, mapClientErrorCode("not_found").key)
        assertEquals(ClientErrorKey.Conflict, mapClientErrorCode("conflict").key)
        assertEquals(ClientErrorKey.QuotaExceeded, mapClientErrorCode("quota_exceeded").key)
        assertEquals(ClientErrorKey.RateLimited, mapClientErrorCode("rate_limited").key)
        assertEquals(ClientErrorKey.PayloadTooLarge, mapClientErrorCode("payload_too_large").key)
        assertEquals(ClientErrorKey.UnsupportedMediaType, mapClientErrorCode("unsupported_media_type").key)
        assertEquals(ClientErrorKey.Internal, mapClientErrorCode("internal_error").key)
        assertEquals(ClientErrorKey.Network, mapClientErrorCode("network").key)
        assertEquals(ClientErrorKey.BadResponse, mapClientErrorCode("bad_response").key)
    }

    @Test
    fun mapsHttpFallbacksAndUnknownCodes() {
        assertEquals(ClientErrorKey.Network, mapClientErrorCode("http_0").key)
        assertEquals(ClientErrorKey.Unauthorized, mapClientErrorCode("http_401").key)
        assertEquals(ClientErrorKey.Forbidden, mapClientErrorCode("http_403").key)
        assertEquals(ClientErrorKey.NotFound, mapClientErrorCode("http_404").key)
        assertEquals(ClientErrorKey.Conflict, mapClientErrorCode("http_409").key)
        assertEquals(ClientErrorKey.PayloadTooLarge, mapClientErrorCode("http_413").key)
        assertEquals(ClientErrorKey.RateLimited, mapClientErrorCode("http_429").key)
        assertEquals(ClientErrorKey.Internal, mapClientErrorCode("http_503").key)
        val other = mapClientErrorCode("http_418")
        assertEquals(ClientErrorKey.HttpStatus, other.key)
        assertEquals(418, other.httpStatus)
        assertEquals(ClientErrorKey.Generic, mapClientErrorCode("something_else").key)
        assertEquals(ClientErrorKey.Generic, mapClientErrorCode(null).key)
    }

    @Test
    fun convertsThrowableToTypedUiError() {
        assertEquals(UiMessage.Error("quota_exceeded"), KntException("quota_exceeded", "server detail").toUiMessage())
        assertEquals(UiMessage.Error("unknown"), IllegalStateException("boom").toUiMessage())
    }
}
