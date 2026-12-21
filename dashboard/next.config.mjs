/** @type {import('next').NextConfig} */
export default {
  poweredByHeader: false,
  // The app's live config: short cache so a change reaches phones within minutes.
  async headers() {
    return [{ source: "/live.json", headers: [{ key: "Cache-Control", value: "public, max-age=60, s-maxage=60" }] }];
  },
};
