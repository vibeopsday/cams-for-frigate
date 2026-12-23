package app.cams.client.domain

/** The "Arrange your cameras" step is offered only when there is something to arrange. */
fun showArrange(cameraCount: Int): Boolean = cameraCount >= 2
