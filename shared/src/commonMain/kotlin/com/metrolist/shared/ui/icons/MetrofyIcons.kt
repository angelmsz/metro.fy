@file:Suppress("ktlint:standard:max-line-length")

package com.metrolist.shared.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * UI icons for the player, library and navigation screens, as Compose [ImageVector]s.
 * All vectors are single-color [Color.Black] shapes so they tint cleanly through Material3 Icon.
 */
object MetrofyIcons {
    val HomeOutline: ImageVector
        get() =
            cachedHomeOutline ?: metrofyIcon(
                name = "Metrofy.HomeOutline",
                IconPath(
                    "M12.45,4.9205C12.1715,4.7597 11.8285,4.7597 11.55,4.9205L4.8,8.8176V19.998H8.85V14.598C8.85,14.101 9.2529,13.698 9.75,13.698H14.25C14.7471,13.698 15.15,14.101 15.15,14.598V19.998H19.2V8.8176L12.45,4.9205ZM10.65,3.3617C11.4854,2.8794 12.5146,2.8794 13.35,3.3617L20.1,7.2588C20.6569,7.5803 21,8.1746 21,8.8176V20.898C21,21.3951 20.5971,21.798 20.1,21.798H14.25C13.7529,21.798 13.35,21.3951 13.35,20.898V15.498H10.65V20.898C10.65,21.3951 10.2471,21.798 9.75,21.798H3.9C3.4029,21.798 3,21.3951 3,20.898V8.8176C3,8.1746 3.3431,7.5803 3.9,7.2588L10.65,3.3617Z",
                ),
            ).also { cachedHomeOutline = it }
    private var cachedHomeOutline: ImageVector? = null

    val HomeFilled: ImageVector
        get() =
            cachedHomeFilled ?: metrofyIcon(
                name = "Metrofy.HomeFilled",
                IconPath(
                    "M13.5,1.515a3,3 0,0 0,-3 0L3,5.845a2,2 0,0 0,-1 1.732V21a1,1 0,0 0,1 1h6a1,1 0,0 0,1 -1v-6h4v6a1,1 0,0 0,1 1h6a1,1 0,0 0,1 -1V7.577a2,2 0,0 0,-1 -1.732z",
                ),
            ).also { cachedHomeFilled = it }
    private var cachedHomeFilled: ImageVector? = null

    val SearchOutline: ImageVector
        get() =
            cachedSearchOutline ?: metrofyIcon(
                name = "Metrofy.SearchOutline",
                IconPath(
                    "M10.533,1.279C5.352,1.279 1.126,5.419 1.126,10.558C1.126,15.697 5.352,19.837 10.533,19.837C12.767,19.837 14.823,19.067 16.44,17.779L20.793,22.132C21.183,22.523 21.817,22.523 22.207,22.132C22.598,21.742 22.598,21.108 22.207,20.718L17.863,16.374C19.162,14.785 19.94,12.763 19.94,10.558C19.94,5.419 15.714,1.279 10.533,1.279ZM3.126,10.558C3.126,6.552 6.428,3.279 10.533,3.279C14.638,3.279 17.94,6.552 17.94,10.558C17.94,14.564 14.638,17.837 10.533,17.837C6.428,17.837 3.126,14.564 3.126,10.558Z",
                ),
            ).also { cachedSearchOutline = it }
    private var cachedSearchOutline: ImageVector? = null

    val SearchFilled: ImageVector
        get() =
            cachedSearchFilled ?: metrofyIcon(
                name = "Metrofy.SearchFilled",
                IconPath(
                    "M15.356,10.558c0,2.623 -2.16,4.75 -4.823,4.75s-4.824,-2.127 -4.824,-4.75 2.16,-4.75 4.824,-4.75 4.823,2.127 4.823,4.75",
                ),
                IconPath(
                    "M1.126,10.558c0,-5.14 4.226,-9.28 9.407,-9.28 5.18,0 9.407,4.14 9.407,9.28a9.16,9.16 0,0 1,-2.077 5.816l4.344,4.344a1,1 0,0 1,-1.414 1.414l-4.353,-4.353a9.45,9.45 0,0 1,-5.907 2.058c-5.18,0 -9.407,-4.14 -9.407,-9.28zM10.533,3.278c-4.105,0 -7.407,3.274 -7.407,7.28s3.302,7.279 7.407,7.279 7.407,-3.273 7.407,-7.28c0,-4.005 -3.302,-7.278 -7.407,-7.278z",
                ),
            ).also { cachedSearchFilled = it }
    private var cachedSearchFilled: ImageVector? = null

    val LibraryOutline: ImageVector
        get() =
            cachedLibraryOutline ?: metrofyIcon(
                name = "Metrofy.LibraryOutline",
                IconPath(
                    "M14.25,3.1206C14.5285,2.9598 14.8715,2.9598 15.15,3.1206L20.55,6.2383C20.8285,6.399 21,6.6961 21,7.0177V20.1C21,20.5971 20.5971,21 20.1,21H14.7C14.4613,21 14.2324,20.9052 14.0636,20.7364C13.8948,20.5676 13.8,20.3387 13.8,20.1L13.8,3.9C13.8,3.5785 13.9715,3.2813 14.25,3.1206ZM15.6,5.4588L15.6,19.2H19.2L19.2,7.5373L15.6,5.4588Z",
                ),
                IconPath(
                    "M3.9,21C3.4029,21 3,20.5971 3,20.1L3,3.9C3,3.4029 3.4029,3 3.9,3C4.3971,3 4.8,3.4029 4.8,3.9L4.8,20.1C4.8,20.5971 4.3971,21 3.9,21Z",
                ),
                IconPath(
                    "M9.3,21C8.8029,21 8.4,20.5971 8.4,20.1L8.4,3.9C8.4,3.4029 8.8029,3 9.3,3C9.7971,3 10.2,3.4029 10.2,3.9L10.2,20.1C10.2,20.5971 9.7971,21 9.3,21Z",
                ),
            ).also { cachedLibraryOutline = it }
    private var cachedLibraryOutline: ImageVector? = null

    val LibraryFilled: ImageVector
        get() =
            cachedLibraryFilled ?: metrofyIcon(
                name = "Metrofy.LibraryFilled",
                IconPath(
                    "M3,22a1,1 0,0 1,-1 -1V3a1,1 0,0 1,2 0v18a1,1 0,0 1,-1 1M15.5,2.134A1,1 0,0 0,14 3v18a1,1 0,0 0,1 1h6a1,1 0,0 0,1 -1V6.464a1,1 0,0 0,-0.5 -0.866zM9,2a1,1 0,0 0,-1 1v18a1,1 0,1 0,2 0V3a1,1 0,0 0,-1 -1",
                ),
            ).also { cachedLibraryFilled = it }
    private var cachedLibraryFilled: ImageVector? = null

    val CreatePlus: ImageVector
        get() =
            cachedCreatePlus ?: metrofyIcon(
                name = "Metrofy.CreatePlus",
                IconPath(
                    "M12,1a1,1 0,0 1,1 1v9h9a1,1 0,1 1,0 2h-9v9a1,1 0,1 1,-2 0v-9H2a1,1 0,1 1,0 -2h9V2a1,1 0,0 1,1 -1",
                ),
            ).also { cachedCreatePlus = it }
    private var cachedCreatePlus: ImageVector? = null

    val Play: ImageVector
        get() =
            cachedPlay ?: metrofyIcon(
                name = "Metrofy.Play",
                IconPath(
                    "m7.05,3.606 l13.49,7.788a0.7,0.7 0,0 1,0 1.212L7.05,20.394A0.7,0.7 0,0 1,6 19.788V4.212a0.7,0.7 0,0 1,1.05 -0.606",
                ),
            ).also { cachedPlay = it }
    private var cachedPlay: ImageVector? = null

    val Pause: ImageVector
        get() =
            cachedPause ?: metrofyIcon(
                name = "Metrofy.Pause",
                IconPath(
                    "M5.7,3a0.7,0.7 0,0 0,-0.7 0.7v16.6a0.7,0.7 0,0 0,0.7 0.7h2.6a0.7,0.7 0,0 0,0.7 -0.7L9,3.7a0.7,0.7 0,0 0,-0.7 -0.7zM15.7,3a0.7,0.7 0,0 0,-0.7 0.7v16.6a0.7,0.7 0,0 0,0.7 0.7h2.6a0.7,0.7 0,0 0,0.7 -0.7L19,3.7a0.7,0.7 0,0 0,-0.7 -0.7z",
                ),
            ).also { cachedPause = it }
    private var cachedPause: ImageVector? = null

    val SkipPrevious: ImageVector
        get() =
            cachedSkipPrevious ?: metrofyIcon(
                name = "Metrofy.SkipPrevious",
                IconPath(
                    "M6.3,3a0.7,0.7 0,0 1,0.7 0.7v6.805l11.95,-6.899a0.7,0.7 0,0 1,1.05 0.606v15.576a0.7,0.7 0,0 1,-1.05 0.606L7,13.495V20.3a0.7,0.7 0,0 1,-0.7 0.7H4.7a0.7,0.7 0,0 1,-0.7 -0.7V3.7a0.7,0.7 0,0 1,0.7 -0.7z",
                ),
            ).also { cachedSkipPrevious = it }
    private var cachedSkipPrevious: ImageVector? = null

    val SkipNext: ImageVector
        get() =
            cachedSkipNext ?: metrofyIcon(
                name = "Metrofy.SkipNext",
                IconPath(
                    "M17.7,3a0.7,0.7 0,0 0,-0.7 0.7v6.805L5.05,3.606A0.7,0.7 0,0 0,4 4.212v15.576a0.7,0.7 0,0 0,1.05 0.606L17,13.495V20.3a0.7,0.7 0,0 0,0.7 0.7h1.6a0.7,0.7 0,0 0,0.7 -0.7V3.7a0.7,0.7 0,0 0,-0.7 -0.7z",
                ),
            ).also { cachedSkipNext = it }
    private var cachedSkipNext: ImageVector? = null

    val Shuffle: ImageVector
        get() =
            cachedShuffle ?: metrofyIcon(
                name = "Metrofy.Shuffle",
                IconPath(
                    "M18.788,3.702a1,1 0,0 1,1.414 -1.414L23.914,6l-3.712,3.712a1,1 0,1 1,-1.414 -1.414L20.086,7h-1.518a5,5 0,0 0,-3.826 1.78l-7.346,8.73a7,7 0,0 1,-5.356 2.494H1v-2h1.04a5,5 0,0 0,3.826 -1.781l7.345,-8.73A7,7 0,0 1,18.569 5h1.518l-1.298,-1.298z",
                ),
                IconPath(
                    "M18.788,14.289a1,1 0,0 0,0 1.414L20.086,17h-1.518a5,5 0,0 1,-3.826 -1.78l-1.403,-1.668 -1.306,1.554 1.178,1.4A7,7 0,0 0,18.568 19h1.518l-1.298,1.298a1,1 0,1 0,1.414 1.414L23.914,18l-3.712,-3.713a1,1 0,0 0,-1.414 0zM7.396,6.49l2.023,2.404 -1.307,1.553 -2.246,-2.67a5,5 0,0 0,-3.826 -1.78H1v-2h1.04A7,7 0,0 1,7.396 6.49",
                ),
            ).also { cachedShuffle = it }
    private var cachedShuffle: ImageVector? = null

    val Repeat: ImageVector
        get() =
            cachedRepeat ?: metrofyIcon(
                name = "Metrofy.Repeat",
                IconPath(
                    "M6,2a5,5 0,0 0,-5 5v8a5,5 0,0 0,5 5h1v-2H6a3,3 0,0 1,-3 -3V7a3,3 0,0 1,3 -3h12a3,3 0,0 1,3 3v8a3,3 0,0 1,-3 3h-4.798l1.298,-1.298a1,1 0,1 0,-1.414 -1.414L9.373,19l3.713,3.712a1,1 0,0 0,1.414 -1.414L13.202,20H18a5,5 0,0 0,5 -5V7a5,5 0,0 0,-5 -5z",
                ),
            ).also { cachedRepeat = it }
    private var cachedRepeat: ImageVector? = null

    val RepeatOne: ImageVector
        get() =
            cachedRepeatOne ?: metrofyIcon(
                name = "Metrofy.RepeatOne",
                IconPath(
                    "M1,7a5,5 0,0 1,5 -5h1v2L6,4a3,3 0,0 0,-3 3v8a3,3 0,0 0,3 3h1v2L6,20a5,5 0,0 1,-5 -5zM18,4h-1L17,2h1a5,5 0,0 1,5 5v8a5,5 0,0 1,-5 5h-7.202v-2L18,18a3,3 0,0 0,3 -3L21,7a3,3 0,0 0,-3 -3",
                ),
                IconPath(
                    "M14.5,15.288a1,1 0,0 1,0 1.414L12.202,19l2.298,2.298a1,1 0,0 1,-1.414 1.415L9.373,19l3.713,-3.712a1,1 0,0 1,1.414 0M11.967,3.202l1.008,0.91H9.559v-1.4q1.316,-0.098 1.918,-0.49c0.602,-0.392 0.649,-0.649 0.742,-1.162h1.75V11h-2.002z",
                ),
                IconPath(
                    "m12.975,4.112 l-1.008,-0.91v0.91z",
                ),
            ).also { cachedRepeatOne = it }
    private var cachedRepeatOne: ImageVector? = null

    val SleepTimer: ImageVector
        get() =
            cachedSleepTimer ?: metrofyIcon(
                name = "Metrofy.SleepTimer",
                IconPath(
                    "M12,5.8a7.7,7.7 0,1 0,0 15.4a7.7,7.7 0,1 0,0 -15.4M9.3,2.4h5.4M12,2.4v2.2M12,13.5V9.8",
                    strokeWidth = 2f,
                ),
            ).also { cachedSleepTimer = it }
    private var cachedSleepTimer: ImageVector? = null

    val ConnectDevices: ImageVector
        get() =
            cachedConnectDevices ?: metrofyIcon(
                name = "Metrofy.ConnectDevices",
                IconPath(
                    "M10,19a3,3 0,0 0,3 3h8a3,3 0,0 0,3 -3L24,5a3,3 0,0 0,-3 -3h-8a3,3 0,0 0,-3 3zM13,20a1,1 0,0 1,-1 -1L12,5a1,1 0,0 1,1 -1h8a1,1 0,0 1,1 1v14a1,1 0,0 1,-1 1z",
                ),
                IconPath(
                    "M18.25,7.25a1.25,1.25 0,1 0,-2.5 0,1.25 1.25 0,0 0,2.5,0M17,16a1.5,1.5 0,1 1,0 -3,1.5 1.5 0,0 1,0 3m-3.5,-1.5a3.5,3.5 0,1 0,7 0,3.5 3.5 0,0 0,-7,0M0,4a2,2 0,0 1,2 -2h5v2L2,4v11h5v2L2,17a2,2 0,0 1,-2 -2zM7,22L4,22v-2h3z",
                ),
            ).also { cachedConnectDevices = it }
    private var cachedConnectDevices: ImageVector? = null

    val Share: ImageVector
        get() =
            cachedShare ?: metrofyIcon(
                name = "Metrofy.Share",
                IconPath(
                    "M18.5,4a1.5,1.5 0,1 0,0 3,1.5 1.5 0,0 0,0,-3M15,5.5a3.5,3.5 0,1 1,1.006 2.455L9,12l7.006,4.045a3.5,3.5 0,1 1,-0.938 1.768l-6.67,-3.85a3.5,3.5 0,1 1,0 -3.924l6.67,-3.852A3.5,3.5 0,0 1,15 5.5m-9.5,5a1.5,1.5 0,1 0,0 3,1.5 1.5 0,0 0,0,-3m13,6.5a1.5,1.5 0,1 0,-0.001 3,1.5 1.5 0,0 0,0.001,-3",
                ),
            ).also { cachedShare = it }
    private var cachedShare: ImageVector? = null

    val Queue: ImageVector
        get() =
            cachedQueue ?: metrofyIcon(
                name = "Metrofy.Queue",
                IconPath(
                    "M21,22L3,22v-2h18zM21,16L3,16v-2h18zM2.05,6.546a3.5,3.5 0,0 1,3.5 -3.5h13a3.5,3.5 0,0 1,0 7h-13a3.5,3.5 0,0 1,-3.5 -3.5m3.5,-1.5a1.5,1.5 0,0 0,0 3h13a1.5,1.5 0,0 0,0 -3z",
                ),
            ).also { cachedQueue = it }
    private var cachedQueue: ImageVector? = null

    val AddToQueue: ImageVector
        get() =
            cachedAddToQueue ?: metrofyIcon(
                name = "Metrofy.AddToQueue",
                IconPath(
                    "M10.929,5C10.976,4.673 11,4.34 11,4C11,3.66 10.976,3.327 10.929,3H18.55C20.483,3 22.05,4.567 22.05,6.5C22.05,8.433 20.483,10 18.55,10H7.607C8.453,9.491 9.182,8.807 9.745,8H18.55C19.378,8 20.05,7.328 20.05,6.5C20.05,5.672 19.378,5 18.55,5H10.929Z",
                ),
                IconPath("M3,16H21V14H3V16Z"),
                IconPath("M3,22H21V20H3V22Z"),
                IconPath("M5,3H8V5H5V8H3V5H0L0,3H3V0L5,0V3Z"),
            ).also { cachedAddToQueue = it }
    private var cachedAddToQueue: ImageVector? = null

    val ChevronDown: ImageVector
        get() =
            cachedChevronDown ?: metrofyIcon(
                name = "Metrofy.ChevronDown",
                IconPath(
                    "M2.793,8.043a1,1 0,0 1,1.414 0L12,15.836l7.793,-7.793a1,1 0,1 1,1.414 1.414L12,18.664 2.793,9.457a1,1 0,0 1,0 -1.414",
                ),
            ).also { cachedChevronDown = it }
    private var cachedChevronDown: ImageVector? = null

    val MoreVert: ImageVector
        get() =
            cachedMoreVert ?: metrofyIcon(
                name = "Metrofy.MoreVert",
                IconPath(
                    "M10.5,4.5a1.5,1.5 0,1 0,3 0,1.5 1.5 0,0 0,-3,0m0,15a1.5,1.5 0,1 0,3 0,1.5 1.5 0,0 0,-3,0m0,-7.5a1.5,1.5 0,1 0,3 0,1.5 1.5 0,0 0,-3,0",
                ),
            ).also { cachedMoreVert = it }
    private var cachedMoreVert: ImageVector? = null

    val AddCircleOutline: ImageVector
        get() =
            cachedAddCircleOutline ?: metrofyIcon(
                name = "Metrofy.AddCircleOutline",
                IconPath(
                    "M11.999,3a9,9 0,1 0,0 18,9 9,0 0,0 0,-18m-11,9c0,-6.075 4.925,-11 11,-11s11,4.925 11,11 -4.925,11 -11,11 -11,-4.925 -11,-11",
                ),
                IconPath(
                    "M17.999,12a1,1 0,0 1,-1 1h-4v4a1,1 0,1 1,-2 0v-4h-4a1,1 0,1 1,0 -2h4V7a1,1 0,1 1,2 0v4h4a1,1 0,0 1,1 1",
                ),
            ).also { cachedAddCircleOutline = it }
    private var cachedAddCircleOutline: ImageVector? = null

    val CheckCircleFilled: ImageVector
        get() =
            cachedCheckCircleFilled ?: metrofyIcon(
                name = "Metrofy.CheckCircleFilled",
                IconPath(
                    "M1,12C1,5.925 5.925,1 12,1s11,4.925 11,11 -4.925,11 -11,11S1,18.075 1,12m16.398,-2.38a1,1 0,0 0,-1.414 -1.413l-6.011,6.01 -1.894,-1.893a1,1 0,0 0,-1.414 1.414l3.308,3.308z",
                    fillType = PathFillType.EvenOdd,
                ),
            ).also { cachedCheckCircleFilled = it }
    private var cachedCheckCircleFilled: ImageVector? = null

    val CheckMark: ImageVector
        get() =
            cachedCheckMark ?: metrofyIcon(
                name = "Metrofy.CheckMark",
                IconPath(
                    "M21.707,4.805a1,1 0,0 1,0 1.414L8.024,19.902l-5.731,-5.73a1,1 0,1 1,1.414 -1.415l4.317,4.317L20.293,4.805a1,1 0,0 1,1.414 0",
                ),
            ).also { cachedCheckMark = it }
    private var cachedCheckMark: ImageVector? = null

    val DownloadCircleOutline: ImageVector
        get() =
            cachedDownloadCircleOutline ?: metrofyIcon(
                name = "Metrofy.DownloadCircleOutline",
                IconPath(
                    "M12,3a9,9 0,1 0,0 18,9 9,0 0,0 0,-18M1,12C1,5.925 5.925,1 12,1s11,4.925 11,11 -4.925,11 -11,11S1,18.075 1,12",
                ),
                IconPath(
                    "M12,6.05a1,1 0,0 1,1 1v7.486l1.793,-1.793a1,1 0,1 1,1.414 1.414L12,18.364l-4.207,-4.207a1,1 0,1 1,1.414 -1.414L11,14.536V7.05a1,1 0,0 1,1 -1",
                ),
            ).also { cachedDownloadCircleOutline = it }
    private var cachedDownloadCircleOutline: ImageVector? = null

    val DownloadedCircleFilled: ImageVector
        get() =
            cachedDownloadedCircleFilled ?: metrofyIcon(
                name = "Metrofy.DownloadedCircleFilled",
                IconPath(
                    "M1,12C1,5.925 5.925,1 12,1s11,4.925 11,11 -4.925,11 -11,11S1,18.075 1,12m12,-4.95a1,1 0,0 0,-2 0v7.486l-1.793,-1.793a1,1 0,0 0,-1.414 1.414L12,18.364l4.207,-4.207a1,1 0,0 0,-1.414 -1.415L13,14.535z",
                    fillType = PathFillType.EvenOdd,
                ),
            ).also { cachedDownloadedCircleFilled = it }
    private var cachedDownloadedCircleFilled: ImageVector? = null

    val SortArrows: ImageVector
        get() =
            cachedSortArrows ?: metrofyIcon(
                name = "Metrofy.SortArrows",
                IconPath(
                    "M7,8.6L12,4L17,8.6M7,15.4L12,20L17,15.4",
                    strokeWidth = 2f,
                ),
                IconPath("M3,11h18v2H3z"),
            ).also { cachedSortArrows = it }
    private var cachedSortArrows: ImageVector? = null

    val GridView: ImageVector
        get() =
            cachedGridView ?: metrofyIcon(
                name = "Metrofy.GridView",
                IconPath(
                    "M4.4,3h4.2A1.4,1.4 0 0 1 10,4.4v4.2A1.4,1.4 0 0 1 8.6,10H4.4A1.4,1.4 0 0 1 3,8.6V4.4A1.4,1.4 0 0 1 4.4,3zM15.4,3h4.2A1.4,1.4 0 0 1 21,4.4v4.2A1.4,1.4 0 0 1 19.6,10h-4.2A1.4,1.4 0 0 1 14,8.6V4.4A1.4,1.4 0 0 1 15.4,3zM4.4,14h4.2A1.4,1.4 0 0 1 10,15.4v4.2A1.4,1.4 0 0 1 8.6,21H4.4A1.4,1.4 0 0 1 3,19.6v-4.2A1.4,1.4 0 0 1 4.4,14zM15.4,14h4.2A1.4,1.4 0 0 1 21,15.4v4.2A1.4,1.4 0 0 1 19.6,21h-4.2A1.4,1.4 0 0 1 14,19.6v-4.2A1.4,1.4 0 0 1 15.4,14z",
                    strokeWidth = 1.8f,
                ),
            ).also { cachedGridView = it }
    private var cachedGridView: ImageVector? = null

    val ListView: ImageVector
        get() =
            cachedListView ?: metrofyIcon(
                name = "Metrofy.ListView",
                IconPath(
                    "M22,5L8,5L8,3h14zM22,21L8,21v-2h14zM22,13L8,13v-2h14zM5,4a1.5,1.5 0,1 1,-3 0,1.5 1.5 0,0 1,3,0m0,8a1.5,1.5 0,1 1,-3 0,1.5 1.5 0,0 1,3,0m0,8a1.5,1.5 0,1 1,-3 0,1.5 1.5 0,0 1,3,0",
                ),
            ).also { cachedListView = it }
    private var cachedListView: ImageVector? = null

    val PinFilled: ImageVector
        get() =
            cachedPinFilled ?: metrofyIcon(
                name = "Metrofy.PinFilled",
                IconPath(
                    "M13.158,2.089a3.72,3.72 0,0 1,5.258 0l3.495,3.495a3.72,3.72 0,0 1,0 5.258l-5.08,5.08 -1.83,6.831 -6.17,-6.17 -6.124,6.124a1,1 0,0 1,-1.414 -1.414l6.124,-6.124L1.247,9l6.83,-1.83z",
                ),
            ).also { cachedPinFilled = it }
    private var cachedPinFilled: ImageVector? = null

    val HeartFilled: ImageVector
        get() =
            cachedHeartFilled ?: metrofyIcon(
                name = "Metrofy.HeartFilled",
                IconPath(
                    "M8.667,1.912a6.257,6.257 0,0 0,-7.462 7.677c0.24,0.906 0.683,1.747 1.295,2.457l7.955,9.482a2.015,2.015 0,0 0,3.09 0l7.956,-9.482a6.19,6.19 0,0 0,1.382 -5.234l-0.49,0.097 0.49,-0.099a6.3,6.3 0,0 0,-5.162 -4.98h-0.002a6.24,6.24 0,0 0,-5.295 1.65,0.623 0.623 0,0 1,-0.848 0 6.26,6.26 0,0 0,-2.91 -1.568z",
                ),
            ).also { cachedHeartFilled = it }
    private var cachedHeartFilled: ImageVector? = null

    val HeartOutline: ImageVector
        get() =
            cachedHeartOutline ?: metrofyIcon(
                name = "Metrofy.HeartOutline",
                IconPath(
                    "M5.21,1.57a6.76,6.76 0,0 1,6.708 1.545,0.124 0.124,0 0,0 0.165,0 6.74,6.74 0,0 1,5.715 -1.78l0.004,0.001a6.8,6.8 0,0 1,5.571 5.376v0.003a6.69,6.69 0,0 1,-1.49 5.655l-7.954,9.48a2.518,2.518 0,0 1,-3.857 0L2.12,12.37A6.68,6.68 0,0 1,0.627 6.714,6.76 6.76 0,0 1,5.21,1.57m3.12,1.803a4.757,4.757 0,0 0,-5.74 3.725l-0.001,0.002a4.68,4.68 0,0 0,1.049 3.969l0.009,0.01 7.958,9.485a0.518,0.518 0,0 0,0.79 0l7.968,-9.495a4.69,4.69 0,0 0,1.049 -3.965,4.8 4.8 0,0 0,-3.931 -3.794 4.74,4.74 0,0 0,-4.023 1.256l-0.008,0.008a2.123,2.123 0,0 1,-2.9 0l-0.007,-0.007a4.76,4.76 0,0 0,-2.214 -1.194z",
                ),
            ).also { cachedHeartOutline = it }
    private var cachedHeartOutline: ImageVector? = null

    val CameraScan: ImageVector
        get() =
            cachedCameraScan ?: metrofyIcon(
                name = "Metrofy.CameraScan",
                IconPath(
                    "M5,7.4h3.1l1.25,-2.25a1.9,1.9 0 0 1 1.65,-0.95h2a1.9,1.9 0 0 1 1.65,0.95L15.9,7.4H19a2,2 0 0 1 2,2v8.6a2,2 0 0 1 -2,2H5a2,2 0 0 1 -2,-2V9.4a2,2 0 0 1 2,-2zM12,10a3.4,3.4 0 1 0,0 6.8a3.4,3.4 0 1 0,0 -6.8z",
                    strokeWidth = 2f,
                ),
            ).also { cachedCameraScan = it }
    private var cachedCameraScan: ImageVector? = null

    val EditPencil: ImageVector
        get() =
            cachedEditPencil ?: metrofyIcon(
                name = "Metrofy.EditPencil",
                IconPath(
                    "M17.318,1.975a3.329,3.329 0,1 1,4.707 4.707L8.451,20.256c-0.49,0.49 -1.082,0.867 -1.735,1.103L2.34,22.94a1,1 0,0 1,-1.28 -1.28l1.581,-4.376a4.7,4.7 0,0 1,1.103 -1.735zM20.611,3.389a1.33,1.33 0,0 0,-1.88 0L5.159,16.963c-0.283,0.283 -0.5,0.624 -0.636,1l-0.857,2.372 2.371,-0.857a2.7,2.7 0,0 0,1.001 -0.636L20.611,5.268a1.33,1.33 0,0 0,0 -1.879",
                ),
            ).also { cachedEditPencil = it }
    private var cachedEditPencil: ImageVector? = null

    val SettingsGear: ImageVector
        get() =
            cachedSettingsGear ?: metrofyIcon(
                name = "Metrofy.SettingsGear",
                IconPath(
                    "M18.41,10.04L20.68,10.55L20.68,13.45L18.41,13.96L17.92,15.15L19.16,17.11L17.11,19.16L15.15,17.92L13.96,18.41L13.45,20.68L10.55,20.68L10.04,18.41L8.85,17.92L6.89,19.16L4.84,17.11L6.08,15.15L5.59,13.96L3.32,13.45L3.32,10.55L5.59,10.04L6.08,8.85L4.84,6.89L6.89,4.84L8.85,6.08L10.04,5.59L10.55,3.32L13.45,3.32L13.96,5.59L15.15,6.08L17.11,4.84L19.16,6.89L17.92,8.85ZM12,7.9a4.1,4.1 0 1 0,0 8.2a4.1,4.1 0 1 0,0 -8.2z",
                    strokeWidth = 1.8f,
                ),
            ).also { cachedSettingsGear = it }
    private var cachedSettingsGear: ImageVector? = null

    val HistoryClock: ImageVector
        get() =
            cachedHistoryClock ?: metrofyIcon(
                name = "Metrofy.HistoryClock",
                IconPath(
                    "M20,11.9C20,7.4265 16.3735,3.8 11.9,3.8C11.4029,3.8 11,3.3971 11,2.9C11,2.4029 11.4029,2 11.9,2C17.3676,2 21.8,6.4324 21.8,11.9C21.8,17.3676 17.3676,21.8 11.9,21.8C6.4324,21.8 2,17.3676 2,11.9C2,11.4029 2.4029,11 2.9,11C3.3971,11 3.8,11.4029 3.8,11.9C3.8,16.3735 7.4265,20 11.9,20C16.3735,20 20,16.3735 20,11.9Z",
                ),
                IconPath(
                    "M7.9212,5.08C7.3831,5.3907 6.6951,5.2063 6.3844,4.6683C6.0737,4.1302 6.2581,3.4421 6.7962,3.1315C7.3343,2.8208 8.0223,3.0052 8.333,3.5433C8.6436,4.0813 8.4593,4.7694 7.9212,5.08Z",
                ),
                IconPath(
                    "M11.0302,6.5C11.0302,6.0029 11.4332,5.6 11.9302,5.6C12.4273,5.6 12.8302,6.0029 12.8302,6.5V11H15.4991C15.9962,11 16.3991,11.4029 16.3991,11.9C16.3991,12.3971 15.9962,12.8 15.4991,12.8H11.0302V6.5Z",
                ),
                IconPath(
                    "M3.502,8.3743C4.04,8.6849 4.7281,8.5006 5.0387,7.9625C5.3494,7.4244 5.165,6.7364 4.6269,6.4257C4.0889,6.1151 3.4008,6.2994 3.0902,6.8375C2.7795,7.3756 2.9639,8.0636 3.502,8.3743Z",
                ),
            ).also { cachedHistoryClock = it }
    private var cachedHistoryClock: ImageVector? = null

    val StatsChart: ImageVector
        get() =
            cachedStatsChart ?: metrofyIcon(
                name = "Metrofy.StatsChart",
                IconPath("M3,3h2v16h16v2H3z"),
                IconPath(
                    "M7,16.8L10,10.2L12.6,15.4L18,6.6",
                    strokeWidth = 2f,
                ),
            ).also { cachedStatsChart = it }
    private var cachedStatsChart: ImageVector? = null

    val NotificationsBell: ImageVector
        get() =
            cachedNotificationsBell ?: metrofyIcon(
                name = "Metrofy.NotificationsBell",
                IconPath(
                    "M4,9.5A1.5,1.5 0 0 1 5.5,8H8l8,-4.5a1.5,1.5 0 0 1 2.25,1.3v14.4A1.5,1.5 0 0 1 16,20.5L8,16H5.5A1.5,1.5 0 0 1 4,14.5zM5.2,16L6.8,19.5C7.15,20.25 8.05,20.55 8.8,20.2L11.2,19.1C11.95,18.75 12.25,17.85 11.9,17.1L9.6,16.9M21.1,7.3a4.6,4.6 0 0 1 0,6.4",
                    strokeWidth = 2f,
                ),
            ).also { cachedNotificationsBell = it }
    private var cachedNotificationsBell: ImageVector? = null

    val PlaylistNote: ImageVector
        get() =
            cachedPlaylistNote ?: metrofyIcon(
                name = "Metrofy.PlaylistNote",
                IconPath(
                    "M6,3h15v15.167a3.5,3.5 0,1 1,-3.5 -3.5L19,14.667L19,5L8,5v13.167a3.5,3.5 0,1 1,-3.5 -3.5L6,14.667zM6,16.667L4.5,16.667a1.5,1.5 0,1 0,1.5 1.5zM19,16.667h-1.5a1.5,1.5 0,1 0,1.5 1.5z",
                ),
            ).also { cachedPlaylistNote = it }
    private var cachedPlaylistNote: ImageVector? = null

    val ProfilePerson: ImageVector
        get() =
            cachedProfilePerson ?: metrofyIcon(
                name = "Metrofy.ProfilePerson",
                IconPath(
                    "M10.165,11.101a2.5,2.5 0,0 1,-0.67 3.766L5.5,17.173A3,3 0,0 0,4 19.771v0.232h16.001v-0.232a3,3 0,0 0,-1.5 -2.598l-3.995,-2.306a2.5,2.5 0,0 1,-0.67 -3.766l0.521,-0.626 0.002,-0.002c0.8,-0.955 1.303,-1.987 1.375,-3.19 0.041,-0.706 -0.088,-1.433 -0.187,-1.727a3.7,3.7 0,0 0,-0.768 -1.334,3.767 3.767 0,0 0,-5.557,0c-0.34,0.37 -0.593,0.82 -0.768,1.334 -0.1,0.294 -0.228,1.021 -0.187,1.727 0.072,1.203 0.575,2.235 1.375,3.19l0.002,0.002zM15.892,11.758 L15.372,12.382a0.5,0.5 0,0 0,0.134 0.753l3.995,2.306a5,5 0,0 1,2.5 4.33v2.232L2,22.003L2,19.77a5,5 0,0 1,2.5 -4.33l3.995,-2.306a0.5,0.5 0,0 0,0.134 -0.753l-0.518,-0.622 -0.002,-0.002c-1,-1.192 -1.735,-2.62 -1.838,-4.356 -0.056,-0.947 0.101,-1.935 0.29,-2.49A5.7,5.7 0,0 1,7.748 2.87a5.77,5.77 0,0 1,8.505 0,5.7 5.7 0,0,1 1.187,2.043c0.189,0.554 0.346,1.542 0.29,2.489 -0.103,1.736 -0.838,3.163 -1.837,4.355m-0.001,0.001",
                ),
            ).also { cachedProfilePerson = it }
    private var cachedProfilePerson: ImageVector? = null

    val Close: ImageVector
        get() =
            cachedClose ?: metrofyIcon(
                name = "Metrofy.Close",
                IconPath(
                    "M3.293,3.293a1,1 0,0 1,1.414 0L12,10.586l7.293,-7.293a1,1 0,1 1,1.414 1.414L13.414,12l7.293,7.293a1,1 0,0 1,-1.414 1.414L12,13.414l-7.293,7.293a1,1 0,0 1,-1.414 -1.414L10.586,12 3.293,4.707a1,1 0,0 1,0 -1.414",
                ),
            ).also { cachedClose = it }
    private var cachedClose: ImageVector? = null

    val BackArrow: ImageVector
        get() =
            cachedBackArrow ?: metrofyIcon(
                name = "Metrofy.BackArrow",
                IconPath(
                    "M13.414,3.5a0.999,0.999 0,0 0,-1.707 -0.707l-9.207,9.2 9.207,9.202a1,1 0,1 0,1.414 -1.413L6.335,13H20.5a1,1 0,0 0,0 -2H6.322l6.799,-6.794a1,1 0,0 0,0.293 -0.707z",
                ),
            ).also { cachedBackArrow = it }
    private var cachedBackArrow: ImageVector? = null

    val ExpandLyrics: ImageVector
        get() =
            cachedExpandLyrics ?: metrofyIcon(
                name = "Metrofy.ExpandLyrics",
                IconPath(
                    "M9.707,14.293a1,1 0,0 1,0 1.414L5.414,20h1.829a1,1 0,0 1,0 2H2v-5.243a1,1 0,0 1,2 0v1.829l4.293,-4.293a1,1 0,0 1,1.414 0m4.586,-4.586a1,1 0,0 1,0 -1.414L18.586,4h-1.829a1,1 0,0 1,0 -2H22v5.243a1,1 0,1 1,-2 0V5.414l-4.293,4.293a1,1 0,0 1,-1.414 0",
                ),
            ).also { cachedExpandLyrics = it }
    private var cachedExpandLyrics: ImageVector? = null
}

private fun metrofyIcon(
    name: String,
    vararg paths: IconPath,
): ImageVector =
    ImageVector
        .Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            paths.forEach { path ->
                addPath(
                    pathData = PathParser().parsePathString(path.pathData).toNodes(),
                    pathFillType = path.fillType,
                    fill = if (path.strokeWidth == null) SolidColor(Color.Black) else null,
                    stroke = if (path.strokeWidth != null) SolidColor(Color.Black) else null,
                    strokeLineWidth = path.strokeWidth ?: 0f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

private data class IconPath(
    val pathData: String,
    val fillType: PathFillType = PathFillType.NonZero,
    val strokeWidth: Float? = null,
)
