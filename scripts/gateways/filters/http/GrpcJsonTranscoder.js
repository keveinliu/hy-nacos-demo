((
  // ──── Protobuf wire types ────
  var WIRE_VARINT          = 0
  var WIRE_LENGTH_DELIMITED = 2

  function encodeVarint(value) {
    var bytes = []
    do {
      var b = value & 0x7f
      value = value >>> 7
      if (value) b |= 0x80
      bytes.push(b)
    } while (value)
    return bytes
  }

  function decodeVarint(bytes, offset) {
    var value = 0, shift = 0
    while (offset < bytes.length) {
      var b = bytes[offset++]
      value |= (b & 0x7f) << shift
      shift += 7
      if (!(b & 0x80)) break
    }
    return { value: value, offset: offset }
  }

  function protoEncode(json, schema) {
    var result = []
    if (!json || !schema) return result
    for (var i = 0; i < schema.length; i++) {
      var field = schema[i], value = json[field.name]
      if (value === undefined || value === null) continue
      if (field.type === 'string') {
        result = result.concat(encodeVarint((field.field << 3) | 2))
        var s = String(value)
        result = result.concat(encodeVarint(s.length))
        for (var j = 0; j < s.length; j++) result.push(s.charCodeAt(j) & 0xff)
      }
    }
    return result
  }

  function protoDecode(bytes, schema) {
    var result = {}, schemaByField = {}
    for (var i = 0; i < schema.length; i++) schemaByField[schema[i].field] = schema[i]
    var offset = 0
    while (offset < bytes.length) {
      var key = decodeVarint(bytes, offset)
      offset = key.offset
      var fn = key.value >>> 3, wt = key.value & 0x07
      var s = schemaByField[fn]
      if (!s) {
        if (wt === 0) { offset = decodeVarint(bytes, offset).offset }
        else if (wt === 2) { var l = decodeVarint(bytes, offset); offset = l.offset + l.value }
        continue
      }
      if (wt === 2) {
        var l = decodeVarint(bytes, offset)
        offset = l.offset
        var str = ''
        for (var k = 0; k < l.value; k++) str += String.fromCharCode(bytes[offset + k])
        offset += l.value
        result[s.name] = str
      }
    }
    return result
  }

  function encodeGrpcFrame(protoBytes) {
    var len = protoBytes.length
    return [0, (len >>> 24) & 0xff, (len >>> 16) & 0xff, (len >>> 8) & 0xff, len & 0xff].concat(protoBytes)
  }

  function decodeGrpcFrame(bytes) {
    if (bytes.length < 5) return null
    var len = ((bytes[1] & 0xff) << 24) | ((bytes[2] & 0xff) << 16) | ((bytes[3] & 0xff) << 8) | (bytes[4] & 0xff)
    if (bytes.length < 5 + len) return null
    return bytes.slice(5, 5 + len)
  }

  function makeFilter(config, resources) {
    var methodPath = config.methodPath || '/com.example.demo.common.api.ServiceAApi/greeting'
    var requestSchema = config.requestSchema || [{ name: 'name', field: 1, type: 'string' }]
    var responseSchema = config.responseSchema || [{ name: 'message', field: 1, type: 'string' }]

    console.log('[GrpcJsonTranscoder] methodPath:', methodPath)

    return pipeline($=>$
      .decodeHTTPRequest()
      .handleMessageStart(function (msg) {
        console.log('[GrpcJsonTranscoder] original path:', msg.head.path)
      })
      .replaceData(function (data) {
        var arr = new Uint8Array(data), str = ''
        for (var i = 0; i < arr.length; i++) str += String.fromCharCode(arr[i])
        console.log('[GrpcJsonTranscoder] request body:', str)

        var json = JSON.parse(str || '{}')
        var protoBytes = protoEncode(json, requestSchema)
        var grpcFrame = encodeGrpcFrame(protoBytes)
        console.log('[GrpcJsonTranscoder] proto:', protoBytes.length, 'bytes, frame:', grpcFrame.length, 'bytes')

        var buf = new ArrayBuffer(grpcFrame.length)
        var out = new Uint8Array(buf)
        for (var j = 0; j < grpcFrame.length; j++) out[j] = grpcFrame[j]
        return new Data(buf)
      })
      .handleMessageStart(function (msg) {
        msg.head.path = methodPath
        msg.head.headers.set('content-type', 'application/grpc')
        msg.head.headers.set('te', 'trailers')
        console.log('[GrpcJsonTranscoder] gRPC path:', methodPath)
      })
      .encodeHTTPRequest()
      .pipeNext()
    )
  }

  return makeFilter
))()
