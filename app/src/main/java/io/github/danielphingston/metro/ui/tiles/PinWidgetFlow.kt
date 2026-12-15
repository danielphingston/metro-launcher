package io.github.danielphingston.metro.ui.tiles

/**
 * Adding a widget that an app asked to pin (`ACTION_CONFIRM_PIN_APPWIDGET`), once the user says
 * add. The order matters, and is the one the platform's own launcher uses: allocate an id, bind it
 * to the widget's provider (asking with the system's dialog when Metro may not bind that provider
 * yet), and only then accept the request with that id. Accepting does not bind anything by
 * itself: it only tells the app which id it got, so the app saves its settings under that id. An
 * id accepted unbound has no widget behind it, and its tile can only show "tap to set up again".
 *
 * Every way out that doesn't add the tile frees the id. Pure logic over [System], so it can be
 * tested without the widget service; main thread.
 */
internal class PinWidgetFlow(private val system: System) {
    /** What the flow needs from the widget service, the pin request and the activity. */
    interface System {
        /** A new id from Metro's widget host, or null when the widget service is gone. */
        fun allocate(): Int?

        /** Binds [id] to the requested widget if Metro may do so without asking; false otherwise or on failure. */
        fun bindIfAllowed(id: Int): Boolean

        /** Opens the system's dialog that asks whether Metro may bind [id]; false when it can't be opened. */
        fun askToBind(id: Int): Boolean

        /** Whether [id] is bound to a widget now. */
        fun isBound(id: Int): Boolean

        /** Accepts the pin request with [id]; false when the request is gone or refused. */
        fun accept(id: Int): Boolean

        /** Puts the tile of [id] on Start. */
        fun addTile(id: Int)

        /** Frees [id]. */
        fun release(id: Int)

        /** Closes the dialog. */
        fun finish(added: Boolean)
    }

    /** The id waiting for the system's bind dialog, if any; kept across the activity being recreated. */
    var pendingId: Int? = null
        private set

    /** The user tapped add. */
    fun add() {
        if (pendingId != null) return // Already asking; a second tap must not allocate another id.
        val id = system.allocate() ?: return system.finish(added = false)
        if (system.bindIfAllowed(id)) return accept(id)
        pendingId = id
        if (!system.askToBind(id)) fail(id)
    }

    /** The system's bind dialog answered for the pending id. */
    fun onBindResult(allowed: Boolean) {
        val id = pendingId ?: return
        // Some phones report OK from the dialog without binding: only a bound id is worth a tile.
        if (allowed && system.isBound(id)) accept(id) else fail(id)
    }

    /** After the activity was recreated while the bind dialog was up. */
    fun restore(id: Int) {
        pendingId = id
    }

    /** The dialog closed for good while the bind dialog was up: frees the id it was asking about. */
    fun abandon() {
        val id = pendingId ?: return
        pendingId = null
        system.release(id)
    }

    private fun accept(id: Int) {
        pendingId = null
        if (!system.accept(id)) return fail(id)
        system.addTile(id)
        system.finish(added = true)
    }

    private fun fail(id: Int) {
        pendingId = null
        system.release(id)
        system.finish(added = false)
    }
}
