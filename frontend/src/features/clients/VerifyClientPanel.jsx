import { useState } from 'react';
import Card from '../../components/common/Card';
import Button from '../../components/common/Button';
import Input from '../../components/common/Input';
import Badge from '../../components/common/Badge';

function VerifyClientPanel({ verificationStatus, onVerify, loading }) {
  const [documentName, setDocumentName] = useState('');
  const normalizedStatus = String(verificationStatus || '').toLowerCase();
  const isVerified = normalizedStatus === 'verified';
  const isRejected = normalizedStatus === 'rejected';

  return (
    <Card
      title="Verification"
      subtitle="Attach NRIC reference and mark this client as verified."
      actions={
        isVerified ? (
          <Badge label="Verified" variant="success" />
        ) : isRejected ? (
          <Badge label="Rejected" variant="danger" />
        ) : (
          <Badge label="Pending" variant="warning" />
        )
      }
    >
      {isVerified ? (
        <p className="text-sm text-crm-textMuted">This client has already completed verification.</p>
      ) : isRejected ? (
        <p className="text-sm text-crm-textMuted">
          This client has been rejected. Verification cannot be changed from this state.
        </p>
      ) : (
        <div className="space-y-3">
          <Input
            id="verify-document"
            label="Document Reference (Mock)"
            placeholder="nric-front.jpg"
            value={documentName}
            onChange={(event) => setDocumentName(event.target.value)}
            helperText="Upload is mocked. Enter a file name placeholder for verification logs."
            aria-label="Verification document name"
          />
          <Button loading={loading} onClick={() => onVerify({ documentName })}>
            Verify Client
          </Button>
        </div>
      )}
    </Card>
  );
}

export default VerifyClientPanel;
