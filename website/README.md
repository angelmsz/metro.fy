# Website

One static page in English and Spanish, with no cookies or analytics. Open `public/index.html` to view it.

The English text is in the HTML and the Spanish text is in the `es` object at the end of the file. Change both together.

The 3D metronome is made with [three.js](https://threejs.org) (MIT). Its source is `3d/metronome.js` and the page loads the built file, `public/metronome.js`. After changing the source or `public/img/player.webp`, build it again from `3d/` with `npm install` and `npm run build`. Browsers without WebGL get a flat version.

To publish the site on Firebase Hosting, run this from this folder:

```sh
npx firebase-tools login
npx firebase-tools deploy --only hosting
```

The font is Bricolage Grotesque, under the [Open Font License](public/fonts/OFL.txt).
