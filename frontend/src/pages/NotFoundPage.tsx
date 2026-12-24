import { Link } from 'react-router-dom';
import { Empty } from '../components/ui';
import { useDocumentTitle } from '../hooks/useDocumentTitle';

export function NotFoundPage() {
  useDocumentTitle('Page not found');
  return (
    <>
      <h1>Page not found</h1>
      <Empty title="There is nothing at this address.">Check the link, or go back to your accounts.</Empty>
      <Link to="/" className="button button-primary">
        Back to accounts
      </Link>
    </>
  );
}
