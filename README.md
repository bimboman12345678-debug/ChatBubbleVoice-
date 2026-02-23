# Screen Reader App

This Android application provides a Screen Reader functionality using a Foreground Service, MediaProjection API, and Google ML Kit Text Recognition.

## Features

1.  **Main Interface**: Start/Stop toggle button for the service.
2.  **Floating Bubble**: Overlay bubble to trigger screen capture.
3.  **Screen Capture**: Captures the screen using MediaProjection.
4.  **Text Detection**: Uses Google ML Kit to detect text blocks.
5.  **Text Overlay**: Draws translucent orange rectangles over detected text.
6.  **TTS Popup**: Tapping a text block shows a popup with the text and a Speak button.
7.  **Text-to-Speech**: Reads the selected text aloud.

## Permissions

-   FOREGROUND_SERVICE
-   FOREGROUND_SERVICE_MEDIA_PROJECTION
-   SYSTEM_ALERT_WINDOW (Overlay)
-   INTERNET (for ML Kit dependencies if needed, though on-device models are used)

## Usage

1.  Launch the app and grant Overlay permission.
2.  Grant Media Projection permission when prompted.
3.  Tap the "Start Service" button.
4.  A floating bubble will appear. Go to any screen you want to read.
5.  Tap the bubble. The screen will be captured and processed.
6.  Orange rectangles will appear over text.
7.  Tap a rectangle to see the text and hear it read aloud.
