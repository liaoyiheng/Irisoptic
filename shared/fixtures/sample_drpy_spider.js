// Anonymized drpy-style sample spider used by iris-script T6b unit tests.
// Demonstrates req(), pdfa(), pdfh(), pd(), md5(), base64Encode(), base64Decode().
(function () {
  var BASE_URL = "https://mock.irisoptic.invalid";

  function parseCards(html) {
    var nodes = pdfa(html, ".vod-list&&.vod-card");
    var list = [];
    for (var i = 0; i < nodes.length; i++) {
      var card = nodes[i];
      var id = pdfh(card, "a&&data-id");
      var title = pdfh(card, ".title&&Text");
      var pic = pd(card, "img&&src", BASE_URL);
      var remarks = pdfh(card, ".badge&&Text");
      if (id && title) {
        list.push({
          vod_id: id,
          vod_name: title,
          vod_pic: pic,
          vod_remarks: remarks
        });
      }
    }
    return list;
  }

  globalThis.__iris_spider = {
    home: function (ext) {
      var res = req(BASE_URL + "/home", {
        headers: { "X-Spider-Ext": ext || "default" }
      });
      var catNodes = pdfa(res.content, "nav.cats&&a");
      var classes = [];
      for (var i = 0; i < catNodes.length; i++) {
        classes.push({
          type_id: pdfh(catNodes[i], "a&&data-tid"),
          type_name: pdfh(catNodes[i], "a&&Text")
        });
      }
      return JSON.stringify({
        class: classes,
        list: parseCards(res.content)
      });
    },

    category: function (tid, pg, filter, extendJson) {
      var res = req(BASE_URL + "/cat/" + tid + "?pg=" + pg);
      return JSON.stringify({
        page: Number(pg) || 1,
        pagecount: 3,
        list: parseCards(res.content)
      });
    },

    search: function (wd, quick, pg) {
      var res = req(BASE_URL + "/search?wd=" + encodeURIComponent(wd) + "&pg=" + pg);
      return JSON.stringify({
        page: Number(pg) || 1,
        pagecount: 1,
        list: parseCards(res.content)
      });
    },

    detail: function (idsJson) {
      var ids = JSON.parse(idsJson);
      var id = Array.isArray(ids) && ids.length > 0 ? String(ids[0]) : "";
      var res = req(BASE_URL + "/detail/" + id);
      var html = res.content;

      var title = pdfh(html, "h1.vod-title&&Text");
      var pic = pd(html, "img.poster&&src", BASE_URL);
      var remarks = pdfh(html, ".vod-meta .remarks&&Text");
      var year = pdfh(html, ".vod-meta .year&&Text");
      var desc = pdfh(html, ".vod-desc&&Text");

      var epNodes = pdfa(html, ".episodes&&a");
      var epParts = [];
      for (var i = 0; i < epNodes.length; i++) {
        var epName = pdfh(epNodes[i], "a&&Text");
        var epToken = pdfh(epNodes[i], "a&&href");
        epParts.push(epName + "$" + epToken);
      }

      return JSON.stringify({
        list: [
          {
            vod_id: id,
            vod_name: title,
            vod_pic: pic,
            vod_remarks: remarks,
            vod_year: year,
            vod_content: desc,
            vod_play_from: "LineA",
            vod_play_url: epParts.join("#")
          }
        ]
      });
    },

    play: function (flag, id, flagsJson) {
      var sig = md5(flag + ":" + id);
      var tokenB64 = base64Encode(flag + "|" + id);
      var roundtrip = base64Decode(tokenB64);
      var streamUrl =
        BASE_URL +
        "/stream/" +
        id +
        ".m3u8?sig=" +
        sig +
        "&tok=" +
        encodeURIComponent(tokenB64);

      return JSON.stringify({
        parse: 0,
        url: streamUrl,
        header: {
          "X-Iris-Sig": sig,
          "X-Iris-Echo": roundtrip
        }
      });
    }
  };
})();
