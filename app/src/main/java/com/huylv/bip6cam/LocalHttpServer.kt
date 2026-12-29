package com.huylv.bip6cam

import fi.iki.elonen.NanoHTTPD

class LocalHttpServer(
    port: Int = 8080,
    private val onCommand: (String) -> String
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri
        if (uri == "/cmd") {
            val action = session.parameters["action"]?.firstOrNull() ?: "status"
            val jsonResponse = onCommand(action)
            val res = newFixedLengthResponse(Response.Status.OK, "application/json", jsonResponse)
            res.addHeader("Access-Control-Allow-Origin", "*")
            return res
        }
        return newFixedLengthResponse(
            Response.Status.OK,
            "application/json",
            """{"ok":false,"msg":"Use /cmd?action=..."}"""
        )
    }
}
