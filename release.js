const downloadLinks = document.querySelectorAll('[data-apk-download]');
const version = document.querySelector('[data-release-version]');

async function showLatestApk() {
  const response = await fetch(
    'https://api.github.com/repos/hp8crn9vmd-code/NewEra/releases/latest',
    { headers: { Accept: 'application/vnd.github+json' }, signal: AbortSignal.timeout(5000) }
  );
  if (!response.ok) return;

  const release = await response.json();
  if (!/^v\d+\.\d+\.\d+$/.test(release.tag_name) || !Array.isArray(release.assets)) return;

  const name = `NewEra-${release.tag_name.slice(1)}-com.newera.app.apk`;
  const expectedUrl = `https://github.com/hp8crn9vmd-code/NewEra/releases/download/${release.tag_name}/${name}`;
  if (!release.assets.some(asset => asset.name === name && asset.browser_download_url === expectedUrl)) return;

  for (const link of downloadLinks) {
    link.href = expectedUrl;
  }
  version.textContent = release.tag_name;
  version.hidden = false;
}

showLatestApk().catch(() => {
  // Keep the latest-release page available when the API cannot be reached.
});
