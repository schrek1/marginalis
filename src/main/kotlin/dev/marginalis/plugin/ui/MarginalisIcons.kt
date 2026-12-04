package dev.marginalis.plugin.ui

import com.intellij.openapi.util.IconLoader
import com.intellij.ui.BadgeIconSupplier
import com.intellij.ui.LayeredIcon
import com.intellij.ui.RowIcon
import com.intellij.util.ui.EmptyIcon
import dev.marginalis.core.AggregateState
import dev.marginalis.core.CommentThread
import dev.marginalis.core.Mark
import dev.marginalis.core.MarkSubject
import dev.marginalis.core.StripeBadge
import dev.marginalis.core.ThreadSignal
import dev.marginalis.core.Turn
import java.awt.Color
import java.util.concurrent.ConcurrentHashMap
import javax.swing.Icon
import javax.swing.SwingConstants

object MarginalisIcons {
    val SubmitRound = load("handBack")
    val Agree = load("agree")

    private val marks: Map<Mark, Icon> = Mark.all().associateWith { mark ->
        val shape = if (mark.step) "step" else mark.subject.name.lowercase()
        load("mark_${shape}_${mark.intent?.name?.lowercase() ?: "none"}")
    }
    private val orphanFrame = load("markOrphanFrame")
    private val markInState = ConcurrentHashMap<Triple<Mark, AggregateState, Boolean>, Icon>()

    val LineMark = marks.getValue(Mark(MarkSubject.LINE, null))
    val ProjectMark = marks.getValue(Mark(MarkSubject.PROJECT, null))

    private val threadSignals = mapOf(
        ThreadSignal.YOUR_MOVE to load("turnYou"),
        ThreadSignal.AGENTS_MOVE to load("turnAgent"),
        ThreadSignal.AGREED to load("turnAgreed"),
        ThreadSignal.AGENT_ON_IT to load("turnWorking"),
    )
    private val turnBadges = mapOf(Turn.USER_OWES to loadByUrl("turnYouBadge"), Turn.AGENT_OWES to loadByUrl("turnAgentBadge"))
    private val signalGap = EmptyIcon.create(3, 16)
    private val noSignal = EmptyIcon.create(16)
    private val markWithSignal = ConcurrentHashMap<Pair<Icon, ThreadSignal?>, Icon>()
    private val markWithStripe = ConcurrentHashMap<Pair<Icon, Color>, Icon>()

    val Brand = load("marginalisToolWindow")

    val MarginTab: Icon = loadByUrl("marginalisToolWindow")
    private val toolWindowBadged = mapOf(
        StripeBadge.BLOCKER to BadgeIconSupplier(Brand).getErrorIcon(true),
        StripeBadge.AWAITING_YOU to badged(Brand, turnBadges.getValue(Turn.USER_OWES)),
    )
    private val liveBolt = load("liveBadge")
    private val toolWindowLive: Map<StripeBadge?, Icon> = mapOf(
        null to withStripeLiveBadge(Brand),
        StripeBadge.BLOCKER to withStripeLiveBadge(toolWindowBadged.getValue(StripeBadge.BLOCKER)),
        StripeBadge.AWAITING_YOU to LiveBadgeIcon(
            Brand,
            liveBolt,
            stripeLive(LiveBadgeIcon.Corner.BOTTOM_LEFT),
            alongside = badged(EmptyIcon.create(Brand), turnBadges.getValue(Turn.USER_OWES)),
        ),
    )
    private val gutterLive = LiveBadgeIcon.Place(LiveBadgeIcon.Corner.BOTTOM_RIGHT, sizeOfBox = 8f / 16, gapOfBox = 1.25f / 16)

    fun mark(mark: Mark): Icon = marks.getValue(mark)

    fun turnSignal(turn: Turn): Icon = threadSignal(ThreadSignal.forTurn(turn))

    fun threadSignal(signal: ThreadSignal): Icon = threadSignals.getValue(signal)

    fun withLeadingSignal(mark: Icon, signal: ThreadSignal?): Icon =
        markWithSignal.computeIfAbsent(mark to signal) {
            RowIcon(mark, signalGap, signal?.let(threadSignals::getValue) ?: noSignal)
        }

    fun withWalkthroughStripe(mark: Icon, stripe: Color): Icon =
        markWithStripe.computeIfAbsent(mark to stripe) { WalkthroughStripeIcon(mark, stripe) }

    fun withTurnBadge(fileIcon: Icon, turn: Turn): Icon = badged(fileIcon, turnBadges.getValue(turn))

    fun toolWindow(badge: StripeBadge?, projectLive: Boolean): Icon =
        if (projectLive) toolWindowLive.getValue(badge) else badge?.let(toolWindowBadged::getValue) ?: Brand

    fun markOf(threads: List<CommentThread>, live: Boolean = false): Icon =
        markInState.computeIfAbsent(Triple(Mark.of(threads), AggregateState.of(threads), live)) { (mark, state, live) ->
            inState(marks.getValue(mark), state).let { if (live) withGutterLiveBadge(it) else it }
        }

    fun withGutterLiveBadge(mark: Icon): Icon = LiveBadgeIcon(mark, liveBolt, gutterLive)

    fun withStripeLiveBadge(toolWindowIcon: Icon): Icon = LiveBadgeIcon(toolWindowIcon, liveBolt, stripeLive(LiveBadgeIcon.Corner.BOTTOM_RIGHT))

    private fun inState(mark: Icon, state: AggregateState): Icon = when (state) {
        AggregateState.RESOLVED -> IconLoader.getTransparentIcon(mark, 0.33f)
        AggregateState.ORPHANED -> LayeredIcon(2).apply {
            setIcon(IconLoader.getTransparentIcon(mark, 0.55f), 0)
            setIcon(orphanFrame, 1)
        }
        AggregateState.OPEN_BLOCKER -> BadgeIconSupplier(mark).errorIcon
        AggregateState.UNREAD -> BadgeIconSupplier(mark).infoIcon
        AggregateState.OPEN -> mark
    }

    private fun badged(base: Icon, badge: Icon): Icon = LayeredIcon(2).apply {
        setIcon(base, 0)
        setIcon(badge, 1, SwingConstants.SOUTH_EAST)
    }

    private fun stripeLive(corner: LiveBadgeIcon.Corner) =
        LiveBadgeIcon.Place(corner, sizeOfBox = 9f / STRIPE_BOX, gapOfBox = 1.25f / STRIPE_BOX)

    private const val STRIPE_BOX = 20f

    private fun load(name: String): Icon = IconLoader.getIcon("/icons/$name.svg", MarginalisIcons::class.java)

    // For icons that end up in file icons: the platform's recent-files history keeps those after an unload, and an icon
    // built from a URL names no class loader, while one loaded by path pins ours.
    private fun loadByUrl(name: String): Icon =
        IconLoader.findIcon(checkNotNull(MarginalisIcons::class.java.getResource("/icons/$name.svg")))!!
}
