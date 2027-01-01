const releases = 'https://github.com/ohmydevops/adb-signal-monitor/releases'
const apk = document.querySelector('a.cta[href$=".apk"]')
// Keep the published direct link usable if the GitHub API is unavailable.
if (apk) {
  fetch('https://api.github.com/repos/ohmydevops/adb-signal-monitor/releases/latest')
    .then(response => response.json())
    .then(({tag_name: tag, assets}) => {
      if (!/^v\d+\.\d+\.\d+$/.test(tag) || apk.hasAttribute('aria-busy')) return
      const name = 'dev.ohmydevops.signalmonitor-' + tag.slice(1) + '.apk'
      if (!assets.some(asset => asset.name === name)) return
      apk.href = releases + '/download/' + tag + '/' + name
    }).catch(() => {})
}

for (const link of document.querySelectorAll('a.cta[href$=".apk"], a.cta[href$=".zip"]')) {
  link.addEventListener('click', event => {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return
    if (link.hasAttribute('aria-busy')) return event.preventDefault()
    const label = link.textContent
    link.style.minWidth = link.offsetWidth + 'px'
    link.setAttribute('aria-busy', 'true')
    link.textContent = 'Starting…'
    function reset() {
      clearTimeout(timer)
      link.removeAttribute('aria-busy')
      link.style.minWidth = ''
      link.textContent = label
      window.removeEventListener('pageshow', reset)
      window.navigation?.removeEventListener('navigateerror', reset)
    }
    // Attachment responses cancel navigation. Some browsers expose no such event.
    const timer = setTimeout(reset, 4500)
    window.addEventListener('pageshow', reset)
    window.navigation?.addEventListener('navigateerror', reset)
  })
}
