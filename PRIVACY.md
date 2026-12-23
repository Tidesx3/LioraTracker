# Liora privacy policy

Last updated: December 23, 2026

Liora is a workout tracker made for personal use. It has no accounts, ads or analytics, and it doesn't send your
data to its developer or to anyone else. Its developer runs no servers; there's one you can run yourself (below).

## What Liora keeps, and where

Your workouts, routines, exercises, body measurements, progress photos and settings are stored on your phone,
in Liora's private storage. Progress photos never go to the phone's shared gallery.

## Google Drive (only if you turn on sync)

Liora asks for access to its own app data folder in your Google Drive (the `drive.appdata` scope) and uses it
only to keep your Liora data and progress photos in sync between your devices. The folder is hidden in Drive
and counts against your own storage. Liora can't see or change any other file in your Drive.

It also keeps copies from earlier days there, so you can go back to one: from the last 7 days, 4 weeks and 12
months in which something changed. Something you delete in Liora can still be in those copies, and the image of a
deleted photo stays in the folder.

You can disconnect in Liora's settings. To remove Liora's data from Drive, open Google Drive on the web, go to
Settings › Manage apps, and delete Liora's hidden app data.

## Your own server (only if you connect one)

Liora can sync with a Liora server that you run on a computer of your own. It then sends your Liora data and progress
photos there, along with the phone's name and language, so you can tell your devices apart and your week starts on the
right day in the browser, and to nobody else. The server keeps
them and makes backups on its own disk (from the last 7 days, 4 weeks and 12 months in which something changed); it
sends nothing anywhere. Something you delete in Liora can still be in those backups, and the image of a deleted photo
stays on the server.

To connect, you can scan the server's QR code. Google's code scanner, a part of Google Play services, does that:
Liora gets the text of the code but never the camera or a picture. Android asks whether Liora may reach devices in
your local network; Liora uses that only for your server.

You can let AI agents work with the server, each with a token of its own that you make on the server's page. No agent
gets in without one. What an agent reads there goes to the AI service it runs on, under that service's terms, and one
you let change things can change your data. The server keeps a list of what they and you changed there for a year, and
copies from before those changes for 30 days, on its own disk. You can disconnect an agent on the same page.

You can disconnect in Liora's settings or on the server's page. To remove the data from the server, delete its folder
or Docker volume.

## Health Connect (only if you connect it)

Liora writes your finished workouts (name, start and end time, notes) to Health Connect, and reads your weight
and body fat to show them in Body. It reads nothing else. You can revoke these permissions in Health Connect
at any time.

## Files you choose

Backups and CSV exports are written only where you choose with Android's file picker, and imports read only
the file you pick.

## Exercise pictures

Pictures of the built-in exercises are downloaded from the free-exercise-db project on GitHub. These requests
carry no data about you or your training.

## Contact

Questions about this policy: open an issue at <https://github.com/Tidesx3/LioraTracker/issues>.
