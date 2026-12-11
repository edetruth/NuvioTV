package com.nuvio.tv.ui.screens.sportslive.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme

/**
 * The Sports & Live design tokens (V2, #96): one place for the section's colours, TV type scale, sizes
 * and focus values, from the approved boards (`docs/superpowers/designs/2026-11-16-sports-live-views`,
 * V2-Header-and-Focus).
 *
 * The boards are drawn in px on the 1920×1080 frame. This app runs a 1080p TV at density 320, so
 * **1 dp = 2 px** (and 1 sp = 2 px at font scale 1): every value below is the board's px value halved.
 */
object SportsLiveTokens {

    /** Board px → dp at 1080p (density 320: 2 px per dp). */
    fun pxToDp(px: Int): Dp = (px / PX_PER_DP).dp

    /** Board px → sp at 1080p (font scale 1). */
    fun pxToSp(px: Int): TextUnit = (px / PX_PER_DP).sp

    const val PX_PER_DP = 2f

    /** Semantic colours: the section's dark broadcast palette, the same under every app theme (#94). */
    object Colors {
        val Background = Color(0xFF0A0D12)
        /** Panels and dialogs. */
        val Surface = Color(0xFF121821)
        val SurfaceRaised = Color(0xFF1F2A36)
        /** A list row at rest. */
        val Row = Color(0xFF141A23)
        /** A list row with focus: [Row] 8 % lighter. */
        val RowFocused = focusFill(Row)
        /** A live game's row tint. */
        val LiveRow = Color(0xFF1C1519)
        /** Outlines of resting controls (filter, icon buttons). */
        val Outline = Color(0xFF2A3442)
        /** Outline of a secondary button. */
        val OutlineStrong = Color(0xFF3A4554)
        /** Hairline dividers. */
        val Divider = Color(0xFF1E2632)

        val TextPrimary = Color(0xFFF2F4F7)
        val TextSecondary = Color(0xFFC7CED8)
        val TextMuted = Color(0xFF9AA4B2)
        /** Tabs not selected, filter options not selected: 70 % white. */
        val TextInactive = TextPrimary.copy(alpha = 0.7f)

        /** Live games only (the dot, the clock, the progress bar): never focus, never a pill fill. */
        val LiveRed = Color(0xFFFF4D57)
        val LiveText = Color(0xFFFFB3B8)
        /** Followed teams: the ★, the left bar, "★ My teams". */
        val FollowedGold = Color(0xFFFFC107)
        /** Replay pill and "stream listed". */
        val ReplayGreen = Color(0xFF7EE0A1)
        val ReplayGreenText = Color(0xFF0B1F12)
        /** Why tags and reminders: blue, so they never read as live (red) or followed (gold). */
        val WhyTagBlue = Color(0xFF6AA8FF)
        val WhyTagText = Color(0xFFCFE1FF)
        val WhyTagBackground = Color(0xFF13233A)
        val WhyTagBorder = Color(0xFF2B4A75)
        /** A switch that is on (#134 Settings): blue already means "you set this", like the reminder bell. */
        val SetBlue = WhyTagBlue
        /** Warnings (sources that did not respond). */
        val WarningAmber = Color(0xFFFFB020)
        val WarningAmberOutline = WarningAmber.copy(alpha = 0.45f)
        /** The focus ring, and the selected tab's underline. */
        val FocusWhite = Color(0xFFFFFFFF)
        /** A selected filter option: a tinted fill, never white. */
        val SelectedTint = Color(0xFF263142)
        /** The primary button's fill and its text. */
        val PrimaryFill = TextPrimary
        val OnPrimary = Background
        /** Team stats bars (#134): the side with the better value, and the other side. */
        val StatBetter = Color(0xFF9AC2FF)
        val StatOther = Color(0xFF4B5A6E)
    }

    /** The TV type scale (board px → sp). Merge with the app font: [SportsLiveTokens.style]. */
    object Type {
        /** Decorative caps headings (matchup top line, NOW PLAYING): 24 px. Anything read to decide or act is [Pill]. */
        val Tag = TextStyle(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.04.em)
        /** The 26 px floor (live.24, audit A2) for status words, periods, ranks and pills: nothing a row reads is smaller. */
        val Pill = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
        /** League tags (live.24, audit B2): 26 px grey on every surface. */
        val LeagueTag = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
        /** Metadata ("Today · 3:30 PM · in 2 h 21 m"): 26 px. */
        val Meta = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
        /** Row names: 30 px. */
        val RowName = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal)
        /** Row scores: 40 px bold, tabular. */
        val RowScore = TextStyle(fontSize = 20.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
        /** The stage's scoreline: 64 px bold, tabular. */
        val StageScore = TextStyle(fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
        /** Group / section headers: 24 px caps, 0.08 em apart. */
        val SectionHeader = TextStyle(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.08.em)
        /** Header tabs: 34 px (selected semibold, others medium). */
        val Tab = TextStyle(fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
        val TabSelected = Tab.copy(fontWeight = FontWeight.SemiBold)
        /** Header controls (filter options, source count): 24 px. */
        val Control = TextStyle(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
        val ControlSelected = Control.copy(fontWeight = FontWeight.SemiBold)
        /** Buttons (Watch, More…): 28 px semibold. */
        val Button = TextStyle(fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
        /** Dual screen's score strip under a tile (#124): 34 px semibold, tabular. */
        val DualStrip = TextStyle(fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
        /** The in-player panel's one-line rows (#140), the row scale in compact form: 26 px names and status. */
        val PanelLine = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
        /** Their scores: 26 px tabular; the leader's set in real bold. */
        val PanelScore = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
        /** Matchday card team name (#1316, design `.tname`): 27 px, one step under [RowName]. */
        val MatchdayTeam = TextStyle(fontSize = pxToSp(27), lineHeight = 17.sp, fontWeight = FontWeight.Bold)
        /** Matchday card status word, detail and league tag (#1316, design `.c-lg` and `.c-badge`): 20 px. */
        val MatchdayMeta = TextStyle(fontSize = pxToSp(20), lineHeight = 13.sp, fontWeight = FontWeight.SemiBold)
        /** Matchday card score (#1316, design `.tscore`): 31 px bold, tabular. */
        val MatchdayScore = TextStyle(fontSize = pxToSp(31), lineHeight = 17.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
        /** The panel's title: 32 px semibold. */
        val PanelTitle = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        /** The Game page's hero score (#134): 96 px bold, tabular. */
        val HeroScore = TextStyle(fontSize = 48.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
        /** A pushed page's title (a team or player name, #134): 52 px bold. */
        val PageTitle = TextStyle(fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold)
    }

    /** Frame, rows, columns and controls (board px → dp). */
    object Size {
        /** Safe area inside the section's content box (the board: top 54, bottom 1026, right 1824 px). */
        val SafeTop = 27.dp
        val SafeBottom = 27.dp
        val SafeEnd = 48.dp
        /**
         * Where the header and list start, from the screen's left edge: the 5 % TV safe line (#1204). The rail is
         * hidden inside Sports & Live ([sportsLiveRailHidden]), so the section's content box starts at x = 0.
         */
        val SafeStart = 48.dp

        /**
         * Where the header row starts (live.20, the user's TV photos: too much room above the tabs): 36 px, so the tab
         * labels (their underline room and the row's slack above them) sit on the 5 % safe line ([SafeTop], 54 px) and
         * only a focused tab's ring reaches into the margin.
         */
        val HeaderTop = 18.dp

        /** The one-line header: 80 px. */
        val HeaderHeight = 40.dp
        /** Header gap between text tabs (32 px), and the tab's own focus padding. */
        val TabGap = 16.dp
        val TabPaddingHorizontal = 6.dp
        /** The selected tab's underline: 4 px, 10 px under the text. */
        val TabUnderline = 2.dp
        val TabUnderlineGap = 5.dp
        /** Header controls: 56 px tall (filter, source icon, refresh), 14 px apart. */
        val ControlHeight = 28.dp
        val ControlGap = 7.dp
        val ControlIcon = 14.dp
        /** Header to list: the list starts at y = 150 px. */
        val HeaderBottomGap = 8.dp

        /** Row heights: live 112, starting soon / upcoming 96, channel 72, just ended 80 px. */
        val RowLive = 56.dp
        val RowSoon = 48.dp
        val RowChannel = 36.dp
        val RowJustEnded = 40.dp
        val RowGap = 6.dp
        /**
         * Row columns: league 160, names 376, scores 96, status 150 px. One tag column on every row type (#134):
         * a ten-letter sport word ("BASKETBALL") fits at the Tag size, and names start at the same x on every row.
         */
        val ColumnLeague = 80.dp
        val ColumnNames = 188.dp
        val ColumnScores = 48.dp
        /** 176 px (live.24): "4th 12:34" on one line and one 26 px pill under it. */
        val ColumnStatus = 88.dp
        /** The list (960 px: 800 + the 160 the hidden rail gave back, #1204) and the stage (720 px). */
        val ListWidth = 480.dp
        val StageWidth = 360.dp
        val StageGap = 24.dp

        /** The in-player panel (#140): 560 px wide (29 % of 1080p), one-line rows 44 px tall, 4 px apart. */
        val PanelWidth = 320.dp
        /**
         * The in-player panel's content inset (#259): its scrim starts at x = 0 (backgrounds bleed), the rows' text
         * starts on the 48 dp safe line, the top and bottom on the 27 dp one.
         */
        val PanelContentStart = 48.dp
        val PanelLine = 22.dp
        val PanelLineGap = 2.dp
        /** A matched panel row's team logos or flags: 36 px, beside the abbreviations. */
        val PanelLogo = 18.dp

        /** Buttons: 72 px tall; the primary at least 200 px wide. */
        val ButtonHeight = 36.dp
        val ButtonMinWidth = 100.dp
        val ButtonGap = 11.dp

        /** A Settings row (#134): 72 px, one line, the label centred. */
        val SettingsRow = 36.dp

        /**
         * Dual screen (V2 board ①): split tiles 32 px apart; the score strip under each tile (its row, with the gap
         * above it). Live.24 (design audit A4): every tile inside the TV safe area, 96 / 54 px at 1080p.
         */
        val DualSideMargin = 48.dp
        val DualGap = 16.dp
        val DualCaption = 32.dp
        /** The TV safe area's top and bottom (54 px at 1080p): no tile or caption above or below it. */
        val DualSafeTop = 27.dp
        /**
         * Big + small (live.24, design audit A4): the small game's caption in the free column under its tile, on two
         * lines (codes and score, then clock and tag), so it is never cut.
         */
        val DualCaptionStacked = 56.dp
        /** Split: the room kept under the strips for the game info overlay (#139), so the tiles sit a little high. */
        val DualInfoRoom = 84.dp
        /** Big + small (#123): side margins (the safe area); the large tile takes 3/4 of the row, the small one 1/4. */
        val DualBigMargin = 48.dp
    }

    /**
     * Followed teams' alert cards (#136): one slim opaque card. The two homes (#101): top right = something asks you
     * (alert and kickoff cards), bottom left = status (toasts, the player's own cards); in dual screen split, the
     * bottom left of the pane the card is not about.
     */
    object Alert {
        /** Inside a dual screen pane, from its bottom left corner. */
        val PaneInset = 12.dp
        val Width = 340.dp
        val Padding = 12.dp
        val Gap = 4.dp
        val Logo = 22.dp
        val Radius = 12.dp
        /** The card's fill: the panel colour, slightly see-through. */
        const val FILL_ALPHA = 0.86f
        val Border = Colors.Outline
        /** The hint line ("OK Watch · ▼ Peek"): secondary, not muted (#95: key hints are read). */
        val Hint = Colors.TextSecondary
        /** A grouped card's dots: the one showing, the others. */
        val DotOn = Colors.TextPrimary
        val DotOff = Colors.TextMuted.copy(alpha = 0.4f)
        val Dot = 5.dp

        /** The peek's label over the peeked game. */
        val PeekLabelFill = Color.Black.copy(alpha = 0.6f)
    }

    /** Corner radii (board px → dp). */
    object Radius {
        /** Rows: 20 px. */
        val Row = 10.dp
        /** Buttons and menu entries: 14 px. */
        val Button = 7.dp
        /** Pills (filter, source icon): fully round. */
        val Pill = 14.dp
        val Badge = 3.dp
        val RowShape = RoundedCornerShape(Row)
        val ButtonShape = RoundedCornerShape(Button)
        val PillShape = RoundedCornerShape(50)
    }

    /** Settings → Sports & Live (#134 phase 6): flat rows, the one help line and the On/Off switch. */
    object Settings {
        /** Rows lift less than list rows (1.02): they span the pane, so 1.03 would touch its edge. */
        const val ROW_LIFT = 1.02f
        val RowGap = 4.dp
        val RowPaddingHorizontal = 14.dp
        /** The switch: a 40 × 22 px track with a 16 px knob, after its "On" / "Off". */
        val SwitchTrackWidth = 20.dp
        val SwitchTrackHeight = 11.dp
        val SwitchKnob = 8.dp
        val SwitchGap = 8.dp
        /** Room above a section title, and the fixed help line: two 22 px lines. */
        val SectionTop = 10.dp
        val HelpLineHeight = 34.dp
        /** Row labels: 30 px; values: 26 px. */
        val Label = TextStyle(fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
        val Value = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
        /** The help line: 22 px. */
        val Help = TextStyle(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    }

    /** The Matchday strip's design numbers (#1316, `matchday-live-simple.html`; board px → dp). */
    object Matchday {
        /** `.card flex 0 0 470px`: three full cards and a peek. */
        val CardWidth = pxToDp(470)
        /** `.card min-height 194px`: grows with the font scale. */
        val CardHeight = pxToDp(194)
        /** `.poster min-height 330px`: the stage grows with the font scale. */
        val StageHeight = pxToDp(330)
        /** `.track gap 22px`. */
        val CardGap = pxToDp(22)
        /** `.card padding 18px 22px`. */
        val CardPaddingHorizontal = pxToDp(22)
        val CardPaddingVertical = pxToDp(18)
    }

    /** The one focus language (#93). */
    object Focus {
        /** Focused: a 4 px white ring. */
        val RingWidth = 2.dp
        /** The primary button's ring sits 4 px off its white fill, so the fill keeps its role. */
        val PrimaryRingGap = 2.dp
        /** Focused: a 1.03 lift. */
        const val LIFT = 1.03f
        /** Matchday cards (#1204, the design's 1.055): the 1.03 lift was hard to see from the sofa. */
        const val MATCHDAY_LIFT = 1.055f
        /**
         * Room a Matchday lane leaves round its cards so the lifted card and its ring are never clipped by the lane (#1207):
         * the lift grows a card by (lift - 1) / 2 of its size on each side, plus the ring. 28 dp covers the full-width
         * hero up to 900 dp wide (24.8 + 2) and every 235 x 104 dp card (6.5 + 2).
         */
        val MatchdayRoom = 28.dp
        /** How far a card of [size] reaches past its own bounds when focused at [lift]. */
        fun overflowOf(size: Dp, lift: Float): Dp = size * ((lift - 1f) / 2f) + RingWidth
        /** Focused: the fill 8 % lighter. */
        const val FILL_LIGHTEN = 0.08f
    }

    /**
     * The one toast card (#134, `SportsLiveToast`): 640 px wide on the raised surface, an icon column whose colour
     * carries the meaning, a 28 px title over a 26 px line, each one line with an ellipsis. It sits bottom left
     * (status), never in the alert cards' top right (#101).
     */
    /** The full player's Sports & Live corner (#138, F8): its starting, waiting and error cards, the toast above them. */
    object Player {
        val CornerStart = 48.dp
        val CornerBottom = 48.dp
        /** Clear of the player's seek bar and controls while they show (upstream lifts its skip button to 122 dp). */
        val ControlsClearance = 122.dp
    }

    object Toast {
        /** The alert cards' width (#136), so a toast stacked under one lines up with it (the board's 640 px + 40). */
        val Width = Alert.Width
        /** Bottom left of the safe area on every screen (the board: x 256, bottom 1026 px), clear of the side rail (F8). */
        val Start = 128.dp
        val Bottom = Size.SafeBottom
        /** Over full-screen video: the player's corner, lined up with its starting card. */
        val StartOverVideo = Player.CornerStart
        val BottomOverVideo = Player.CornerBottom
        val PaddingHorizontal = 12.dp
        val PaddingVertical = 9.dp
        /** Title and line each wrap to this many lines before an ellipsis (#761: "No streams found for this game right now"). */
        const val MaxLines = 2
        val IconColumn = 20.dp
        val IconGap = 10.dp
        val Radius = 10.dp
        /** 28 px semibold title, 26 px line. */
        val Title = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
        val Line = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
        /** "FT" in the icon column. */
        val FinalMark = TextStyle(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold)
    }

    /** Overlay card motion (#101): one set of numbers for toasts and alert cards. */
    object Motion {
        const val ENTER_MS = 200
        const val EXIT_MS = 150
        /** Swapping one card for another in place (OK to countdown): a crossfade, no slide. */
        const val CROSSFADE_MS = 150
        /** A card comes in from its own edge by this much, not across the screen. */
        val TRAVEL = 24.dp
        /** The time-left line on a card that asks something. */
        val TIME_LINE = 2.dp
        const val TIME_LINE_ALPHA = 0.6f

        /** The slide's start offset in px: from the end (right) edge it is positive, from the start (left) edge negative. */
        fun slideOffset(fromEnd: Boolean, travelPx: Int): Int = if (fromEnd) travelPx else -travelPx
    }

    /** More… as a sheet over the stage (#134): 720 px wide, 72 px entries, its title and one status line. */
    object Sheet {
        val Width = 360.dp
        /** The stream picker's sheet (stream picker cleanup): a link's name whole beside its source's name. */
        val PickerWidth = 560.dp
        val Top = Size.HeaderTop + Size.HeaderHeight + Size.HeaderBottomGap
        val End = Size.SafeEnd
        val Bottom = Size.SafeBottom
        val Padding = 16.dp
        val Entry = 36.dp
        val Radius = 12.dp
        /** 36 px semibold title. */
        val Title = TextStyle(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    }

    /** One empty / error card (#134) and the skeleton rows that stand in while a list loads. */
    object State {
        val Padding = 16.dp
        val Gap = 6.dp
        /** 32 px title. */
        val Title = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        val Skeleton = Color(0xFF161D27)
        val SkeletonRows = 5
    }

    /** [base] with focus: each sRGB channel 8 % of the way to white (#93); alpha kept. */
    fun focusFill(base: Color): Color {
        fun up(channel: Float) = channel + (1f - channel) * Focus.FILL_LIGHTEN
        return Color(red = up(base.red), green = up(base.green), blue = up(base.blue), alpha = base.alpha)
    }

    /** [token] in the app's font (the user's font choice), with the token's size, weight and spacing. */
    @Composable
    @ReadOnlyComposable
    fun style(token: TextStyle): TextStyle = MaterialTheme.typography.bodyMedium.merge(token)
}
