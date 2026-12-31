/**
 * Udayan Organization - Google Drive file gateway
 * Deploy as Web App: Execute as Me; access: Anyone.
 * Set Script Properties: UDAYAN_FOLDER_ID and UDAYAN_API_KEY.
 *
 * Requests are JSON POSTs with {apiKey, action, ...}.
 * Keep the API key private; rotate it if exposed.
 */
const PROP_FOLDER = 'UDAYAN_FOLDER_ID';
const PROP_KEY = 'UDAYAN_API_KEY';

function doPost(e) {
  try {
    const body = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    const props = PropertiesService.getScriptProperties();
    if (!body.apiKey || body.apiKey !== props.getProperty(PROP_KEY)) {
      return json_({ ok: false, error: 'unauthorized' });
    }
    const root = DriveApp.getFolderById(props.getProperty(PROP_FOLDER));
    const pending = getOrCreateFolder_(root, 'অনুমোদনের অপেক্ষায়');
    const approved = getOrCreateFolder_(root, 'অনুমোদিত ডকুমেন্ট');
    if (body.action === 'upload') {
      const bytes = Utilities.base64Decode(body.fileData || '');
      if (!bytes.length || bytes.length > 450 * 1024) throw new Error('File must be 450 KB or smaller');
      const name = String(body.fileName || 'document').replace(/[\\/\\?%*:|"<>]/g, '_').slice(0, 100);
      const mime = String(body.mimeType || 'application/octet-stream').slice(0, 100);
      const blob = Utilities.newBlob(bytes, mime, name);
      const file = pending.createFile(blob);
      file.setDescription('Udayan pending document; uploader=' + String(body.uploader || '').slice(0, 60) +
        '; targetMember=' + String(body.targetMember || '').slice(0, 100));
      return json_({ ok: true, fileId: file.getId(), fileName: file.getName(), mimeType: mime });
    }
    if (body.action === 'approve') {
      const file = DriveApp.getFileById(String(body.fileId || ''));
      file.moveTo(approved);
      file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
      return json_({ ok: true, fileId: file.getId(), url: file.getUrl(), downloadUrl: 'https://drive.google.com/uc?export=download&id=' + file.getId() });
    }
    if (body.action === 'reject') {
      DriveApp.getFileById(String(body.fileId || '')).setTrashed(true);
      return json_({ ok: true });
    }
    if (body.action === 'removePublicAccess') {
      DriveApp.getFileById(String(body.fileId || '')).setSharing(DriveApp.Access.PRIVATE, DriveApp.Permission.NONE);
      return json_({ ok: true });
    }
    throw new Error('Unknown action');
  } catch (err) {
    return json_({ ok: false, error: String(err && err.message || err) });
  }
}

function getOrCreateFolder_(parent, name) {
  const folders = parent.getFoldersByName(name);
  return folders.hasNext() ? folders.next() : parent.createFolder(name);
}

function json_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
